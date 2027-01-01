package main

import (
	"encoding/json"
	"log"
	"net/netip"
	"os"
	"strings"
	"sync"
	"time"
)

const defaultStrictStatePath = "/opt/eblocker-icap/network/tor-strict.state"
const strictStateCacheTTL = time.Second

type strictStateFile struct {
	V             int                 `json:"v"`
	Generation    int64               `json:"generation"`
	UpdatedAt     string              `json:"updatedAt"`
	TorState      string              `json:"torState"`
	StrictDevices []strictDeviceEntry `json:"strictDevices"`
}

type strictDeviceEntry struct {
	ID  string   `json:"id"`
	IP4 []string `json:"ip4"`
	IP6 []string `json:"ip6"`
}

// strictStateCache reads the Java-written strict Tor state file with a short
// mtime/size cache. Missing or invalid files never fail-open the firewall;
// they only leave this defense-in-depth check empty and emit a rate-limited
// warning.
type strictStateCache struct {
	path     string
	ttl      time.Duration
	now      func() time.Time
	warn     *strictRateLimitedWarn
	mu       sync.Mutex
	checked  bool
	lastStat time.Time
	modTime  time.Time
	size     int64
	ips      map[string]struct{}
}

type strictRateLimitedWarn struct {
	mu       sync.Mutex
	interval time.Duration
	now      func() time.Time
	last     map[string]time.Time
}

func newStrictRateLimitedWarn(interval time.Duration) *strictRateLimitedWarn {
	if interval <= 0 {
		interval = 30 * time.Second
	}
	return &strictRateLimitedWarn{interval: interval, now: time.Now, last: make(map[string]time.Time)}
}

func (w *strictRateLimitedWarn) warn(category, message string) {
	w.mu.Lock()
	now := w.now()
	if last, ok := w.last[category]; ok && now.Sub(last) < w.interval {
		w.mu.Unlock()
		return
	}
	w.last[category] = now
	w.mu.Unlock()
	log.Printf("%s: %s", category, message)
}

func newStrictStateCache(path string) *strictStateCache {
	return newStrictStateCacheWithTTL(path, strictStateCacheTTL)
}

func newStrictStateCacheWithTTL(path string, ttl time.Duration) *strictStateCache {
	if strings.TrimSpace(path) == "" {
		path = defaultStrictStatePath
	}
	if ttl <= 0 {
		ttl = strictStateCacheTTL
	}
	nowFn := time.Now
	return &strictStateCache{
		path: strings.TrimSpace(path),
		ttl:  ttl,
		now:  nowFn,
		warn: &strictRateLimitedWarn{interval: 30 * time.Second, now: nowFn, last: make(map[string]time.Time)},
		ips:  make(map[string]struct{}),
	}
}

func (c *strictStateCache) refresh() {
	if c == nil {
		return
	}
	c.mu.Lock()
	defer c.mu.Unlock()
	now := c.now()
	if c.checked && now.Sub(c.lastStat) < c.ttl {
		return
	}
	c.checked = true
	c.lastStat = now
	info, err := os.Stat(c.path)
	if err != nil {
		if os.IsNotExist(err) {
			c.warn.warn("strict-state-missing", "tor strict state file unavailable; firewall enforcement remains primary")
		} else {
			c.warn.warn("strict-state-unreadable", "tor strict state file could not be read; firewall enforcement remains primary")
		}
		c.ips = make(map[string]struct{})
		c.modTime = time.Time{}
		c.size = 0
		return
	}
	if info.Mode().IsRegular() && info.ModTime().Equal(c.modTime) && info.Size() == c.size {
		return
	}
	raw, err := os.ReadFile(c.path)
	if err != nil {
		c.warn.warn("strict-state-unreadable", "tor strict state file could not be read; firewall enforcement remains primary")
		c.ips = make(map[string]struct{})
		c.modTime = time.Time{}
		c.size = 0
		return
	}
	var state strictStateFile
	if err := json.Unmarshal(raw, &state); err != nil || state.V != 1 {
		c.warn.warn("strict-state-invalid", "tor strict state file is invalid; firewall enforcement remains primary")
		c.ips = make(map[string]struct{})
		c.modTime = info.ModTime()
		c.size = info.Size()
		return
	}
	ips := make(map[string]struct{})
	for _, device := range state.StrictDevices {
		for _, rawIP := range append(append([]string{}, device.IP4...), device.IP6...) {
			if normalized, ok := normalizeStrictIP(rawIP); ok {
				ips[normalized] = struct{}{}
			}
		}
	}
	c.ips = ips
	c.modTime = info.ModTime()
	c.size = info.Size()
}

func normalizeStrictIP(value string) (string, bool) {
	value = strings.TrimSpace(value)
	if value == "" {
		return "", false
	}
	if index := strings.IndexByte(value, '%'); index >= 0 {
		value = value[:index]
	}
	addr, err := netip.ParseAddr(value)
	if err != nil {
		return "", false
	}
	return addr.Unmap().String(), true
}

func (c *strictStateCache) IsStrictClientIP(ip string) bool {
	if c == nil {
		return false
	}
	normalized, ok := normalizeStrictIP(ip)
	if !ok {
		return false
	}
	c.refresh()
	c.mu.Lock()
	defer c.mu.Unlock()
	_, found := c.ips[normalized]
	return found
}
