package main

import (
	"container/list"
	"crypto/ecdh"
	"crypto/rand"
	"crypto/tls"
	"encoding/binary"
	"fmt"
	"sync"
	"time"
)

const (
	echConfigVersion       uint16 = 0xfe0d
	echKEMX25519HKDFSHA256 uint16 = 0x0020
	echKDFHKDFSHA256       uint16 = 0x0001
	echAEADAES128GCM       uint16 = 0x0001
	echMaxNameLength       uint8  = 255
	echDefaultCacheTTL            = time.Hour
)

// buildECHConfig encodes one RFC 9849 ECHConfig (not the list wrapper). The
// proxy uses X25519/HKDF-SHA256/AES-128-GCM, matching the KEM/KDF/AEAD
// supported by Go's crypto/tls ECH implementation.
func buildECHConfig(publicName string, configID byte, publicKey []byte) ([]byte, error) {
	if publicName == "" || len(publicName) > 255 {
		return nil, fmt.Errorf("invalid ECH public name length")
	}
	if len(publicKey) == 0 || len(publicKey) > 0xffff {
		return nil, fmt.Errorf("invalid ECH public key length")
	}
	body := make([]byte, 0, 64+len(publicName))
	body = append(body, configID)
	body = binary.BigEndian.AppendUint16(body, echKEMX25519HKDFSHA256)
	body = binary.BigEndian.AppendUint16(body, uint16(len(publicKey)))
	body = append(body, publicKey...)
	body = binary.BigEndian.AppendUint16(body, 4)
	body = binary.BigEndian.AppendUint16(body, echKDFHKDFSHA256)
	body = binary.BigEndian.AppendUint16(body, echAEADAES128GCM)
	body = append(body, echMaxNameLength)
	body = append(body, byte(len(publicName)))
	body = append(body, publicName...)
	body = binary.BigEndian.AppendUint16(body, 0) // no ECH extensions

	config := make([]byte, 0, 4+len(body))
	config = binary.BigEndian.AppendUint16(config, echConfigVersion)
	config = binary.BigEndian.AppendUint16(config, uint16(len(body)))
	config = append(config, body...)
	return config, nil
}

func echConfigList(configs ...[]byte) []byte {
	total := 0
	for _, config := range configs {
		total += len(config)
	}
	list := make([]byte, 0, 2+total)
	list = binary.BigEndian.AppendUint16(list, uint16(total))
	for _, config := range configs {
		list = append(list, config...)
	}
	return list
}

func newECHKeyForName(publicName string, configID byte) (tls.EncryptedClientHelloKey, error) {
	priv, err := ecdh.X25519().GenerateKey(rand.Reader)
	if err != nil {
		return tls.EncryptedClientHelloKey{}, fmt.Errorf("generate ECH key: %w", err)
	}
	config, err := buildECHConfig(publicName, configID, priv.PublicKey().Bytes())
	if err != nil {
		return tls.EncryptedClientHelloKey{}, err
	}
	return tls.EncryptedClientHelloKey{
		Config:      config,
		PrivateKey:  priv.Bytes(),
		SendAsRetry: true,
	}, nil
}

type echCacheEntry struct {
	serverName string
	key        tls.EncryptedClientHelloKey
	expires    time.Time
}

// echKeyCache holds one proxy-generated ECH key per outer server name. The
// same key is used to decrypt retries that follow a retry_configs response, and
// cached keys avoid generating fresh keys for every ClientHello.
type echKeyCache struct {
	mu      sync.Mutex
	max     int
	ttl     time.Duration
	now     func() time.Time
	order   *list.List
	entries map[string]*list.Element
}

func newECHKeyCache(max int, ttl time.Duration) *echKeyCache {
	if max <= 0 {
		max = 256
	}
	if ttl <= 0 {
		ttl = echDefaultCacheTTL
	}
	return &echKeyCache{
		max:     max,
		ttl:     ttl,
		now:     time.Now,
		order:   list.New(),
		entries: make(map[string]*list.Element),
	}
}

func (c *echKeyCache) keysForServerName(raw string) ([]tls.EncryptedClientHelloKey, error) {
	outer, err := normalizeDNSName(raw)
	if err != nil {
		return nil, err
	}
	c.mu.Lock()
	defer c.mu.Unlock()
	now := c.now()
	if elem, ok := c.entries[outer]; ok {
		entry := elem.Value.(*echCacheEntry)
		if now.Before(entry.expires) {
			c.order.MoveToFront(elem)
			return []tls.EncryptedClientHelloKey{entry.key}, nil
		}
		c.order.Remove(elem)
		delete(c.entries, outer)
	}
	var idBytes [1]byte
	if _, err := rand.Read(idBytes[:]); err != nil {
		return nil, fmt.Errorf("generate ECH config ID: %w", err)
	}
	key, err := newECHKeyForName(outer, idBytes[0])
	if err != nil {
		return nil, err
	}
	entry := &echCacheEntry{serverName: outer, key: key, expires: now.Add(c.ttl)}
	elem := c.order.PushFront(entry)
	c.entries[outer] = elem
	for len(c.entries) > c.max {
		oldest := c.order.Back()
		if oldest == nil {
			break
		}
		old := oldest.Value.(*echCacheEntry)
		delete(c.entries, old.serverName)
		c.order.Remove(oldest)
	}
	return []tls.EncryptedClientHelloKey{key}, nil
}

// rateLimitedLog suppresses repeated handshake rejection log lines per
// category without ever logging SNI values, certificate details or other
// client-controlled content.
type rateLimitedLog struct {
	mu       sync.Mutex
	interval time.Duration
	now      func() time.Time
	entries  map[string]*rateLimitEntry
	logf     func(format string, args ...any)
}

type rateLimitEntry struct {
	last       time.Time
	suppressed int
}

func newRateLimitedLog(interval time.Duration, logf func(format string, args ...any)) *rateLimitedLog {
	if interval <= 0 {
		interval = 30 * time.Second
	}
	return &rateLimitedLog{
		interval: interval,
		now:      time.Now,
		entries:  make(map[string]*rateLimitEntry),
		logf:     logf,
	}
}

func (l *rateLimitedLog) logReject(category, detail string) {
	if l == nil || l.logf == nil {
		return
	}
	l.mu.Lock()
	now := l.now()
	entry := l.entries[category]
	if entry == nil {
		entry = &rateLimitEntry{}
		l.entries[category] = entry
	}
	if !entry.last.IsZero() && now.Sub(entry.last) < l.interval {
		entry.suppressed++
		l.mu.Unlock()
		return
	}
	suppressed := entry.suppressed
	entry.suppressed = 0
	entry.last = now
	l.mu.Unlock()
	if suppressed > 0 {
		l.logf("rejected ClientHello (%s): %s; %d similar messages suppressed", category, detail, suppressed)
		return
	}
	l.logf("rejected ClientHello (%s): %s", category, detail)
}
