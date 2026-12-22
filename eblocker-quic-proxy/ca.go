package main

import (
	"bytes"
	"container/list"
	"crypto"
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/rand"
	"crypto/rsa"
	"crypto/sha256"
	"crypto/tls"
	"crypto/x509"
	"crypto/x509/pkix"
	"fmt"
	"math/big"
	"os"
	"sync"
	"time"
)

const (
	leafValidity      = 30 * 24 * time.Hour
	leafRefreshMargin = 24 * time.Hour
	clockSkewBackdate = 5 * time.Minute
)

type fileStamp struct {
	modTime time.Time
	size    int64
}

func (s fileStamp) equal(other fileStamp) bool {
	return s.modTime.Equal(other.modTime) && s.size == other.size
}

type caSnapshot struct {
	cert       *x509.Certificate
	signer     crypto.Signer
	certStamp  fileStamp
	keyStamp   fileStamp
	generation uint64
}

type leafCacheItem struct {
	sni        string
	cert       tls.Certificate
	notAfter   time.Time
	generation uint64
}

// CertAuthority loads the eBlocker CA certificate/key pair, reloads it when
// either file changes (mtime or size), and issues/caches short-lived ECDSA
// P-256 leaf certificates per SNI. A cached leaf is stored as a single
// immutable tls.Certificate (certificate chain and key together), so readers
// can never observe a mismatched cert/key pair.
type CertAuthority struct {
	certPath string
	keyPath  string
	maxCache int
	now      func() time.Time

	mu         sync.Mutex
	snapshot   *caSnapshot
	generation uint64
	order      *list.List
	entries    map[string]*list.Element
}

func NewCertAuthority(certPath, keyPath string, maxCache int) (*CertAuthority, error) {
	if maxCache <= 0 {
		maxCache = 1024
	}
	ca := &CertAuthority{
		certPath: certPath,
		keyPath:  keyPath,
		maxCache: maxCache,
		now:      time.Now,
		order:    list.New(),
		entries:  make(map[string]*list.Element),
	}
	ca.mu.Lock()
	defer ca.mu.Unlock()
	stampCert, stampKey, err := statCAFiles(certPath, keyPath)
	if err != nil {
		return nil, err
	}
	snap, err := loadCASnapshot(certPath, keyPath, stampCert, stampKey, ca.now())
	if err != nil {
		return nil, err
	}
	ca.generation = 1
	snap.generation = ca.generation
	ca.snapshot = snap
	return ca, nil
}

func statCAFiles(certPath, keyPath string) (fileStamp, fileStamp, error) {
	certInfo, err := os.Stat(certPath)
	if err != nil {
		return fileStamp{}, fileStamp{}, fmt.Errorf("stat CA certificate: %w", err)
	}
	keyInfo, err := os.Stat(keyPath)
	if err != nil {
		return fileStamp{}, fileStamp{}, fmt.Errorf("stat CA key: %w", err)
	}
	return fileStamp{modTime: certInfo.ModTime(), size: certInfo.Size()},
		fileStamp{modTime: keyInfo.ModTime(), size: keyInfo.Size()}, nil
}

func loadCASnapshot(certPath, keyPath string, stampCert, stampKey fileStamp, now time.Time) (*caSnapshot, error) {
	// Read both files and re-stat afterwards. If either file changed while we
	// were reading, retry so a non-atomic CA update cannot yield a mixed pair.
	var certPEM, keyPEM []byte
	for attempt := 0; attempt < 3; attempt++ {
		var err error
		certPEM, err = os.ReadFile(certPath)
		if err != nil {
			return nil, fmt.Errorf("read CA certificate: %w", err)
		}
		keyPEM, err = os.ReadFile(keyPath)
		if err != nil {
			return nil, fmt.Errorf("read CA key: %w", err)
		}
		afterCert, afterKey, err := statCAFiles(certPath, keyPath)
		if err != nil {
			return nil, err
		}
		if afterCert.equal(stampCert) && afterKey.equal(stampKey) {
			break
		}
		stampCert, stampKey = afterCert, afterKey
		if attempt == 2 {
			return nil, fmt.Errorf("CA files kept changing while being read")
		}
	}

	pair, err := tls.X509KeyPair(certPEM, keyPEM)
	if err != nil {
		return nil, fmt.Errorf("load CA certificate/key pair: %w", err)
	}
	if len(pair.Certificate) == 0 {
		return nil, fmt.Errorf("CA certificate file contains no certificate")
	}
	caCert, err := x509.ParseCertificate(pair.Certificate[0])
	if err != nil {
		return nil, fmt.Errorf("parse CA certificate: %w", err)
	}
	signer, ok := pair.PrivateKey.(crypto.Signer)
	if !ok {
		return nil, fmt.Errorf("CA private key does not implement crypto.Signer")
	}
	pubCert, err := x509.MarshalPKIXPublicKey(caCert.PublicKey)
	if err != nil {
		return nil, fmt.Errorf("marshal CA public key: %w", err)
	}
	pubKey, err := x509.MarshalPKIXPublicKey(signer.Public())
	if err != nil {
		return nil, fmt.Errorf("marshal CA private key public part: %w", err)
	}
	if !bytes.Equal(pubCert, pubKey) {
		return nil, fmt.Errorf("CA certificate and private key do not match")
	}
	if !caCert.BasicConstraintsValid || !caCert.IsCA {
		return nil, fmt.Errorf("CA certificate is not a valid CA (basicConstraints CA:TRUE required)")
	}
	if caCert.KeyUsage != 0 && caCert.KeyUsage&x509.KeyUsageCertSign == 0 {
		return nil, fmt.Errorf("CA certificate lacks keyCertSign key usage")
	}
	if !now.Before(caCert.NotAfter) {
		return nil, fmt.Errorf("CA certificate is expired")
	}
	if caCert.NotBefore.After(now.Add(clockSkewBackdate)) {
		return nil, fmt.Errorf("CA certificate is not yet valid")
	}
	switch key := signer.(type) {
	case *rsa.PrivateKey:
		if key.N.BitLen() < 2048 {
			return nil, fmt.Errorf("RSA CA key must be at least 2048 bits")
		}
	case *ecdsa.PrivateKey:
		if key.Curve != elliptic.P256() && key.Curve != elliptic.P384() {
			return nil, fmt.Errorf("unsupported ECDSA CA curve")
		}
	default:
		return nil, fmt.Errorf("unsupported CA private key type %T", signer)
	}
	return &caSnapshot{
		cert:      caCert,
		signer:    signer,
		certStamp: stampCert,
		keyStamp:  stampKey,
	}, nil
}

// refreshLocked reloads the CA when either file's mtime or size changed. On a
// reload error it returns an error instead of serving stale cached leaves.
func (ca *CertAuthority) refreshLocked() error {
	stampCert, stampKey, err := statCAFiles(ca.certPath, ca.keyPath)
	if err != nil {
		return err
	}
	snap := ca.snapshot
	if snap != nil && snap.certStamp.equal(stampCert) && snap.keyStamp.equal(stampKey) {
		return nil
	}
	next, err := loadCASnapshot(ca.certPath, ca.keyPath, stampCert, stampKey, ca.now())
	if err != nil {
		return err
	}
	ca.generation++
	next.generation = ca.generation
	ca.snapshot = next
	ca.order.Init()
	ca.entries = make(map[string]*list.Element)
	return nil
}

// LeafForSNI returns a cached or freshly generated leaf certificate for sni.
func (ca *CertAuthority) LeafForSNI(sni string) (tls.Certificate, error) {
	name, err := normalizeDNSName(sni)
	if err != nil {
		return tls.Certificate{}, err
	}
	ca.mu.Lock()
	defer ca.mu.Unlock()
	if err := ca.refreshLocked(); err != nil {
		return tls.Certificate{}, err
	}
	snap := ca.snapshot
	now := ca.now()
	if elem, ok := ca.entries[name]; ok {
		item := elem.Value.(*leafCacheItem)
		if item.generation == snap.generation && item.notAfter.Sub(now) > leafRefreshMargin {
			ca.order.MoveToFront(elem)
			return item.cert, nil
		}
		ca.order.Remove(elem)
		delete(ca.entries, name)
	}

	cert, notAfter, err := ca.generateLeafLocked(snap, name, now)
	if err != nil {
		return tls.Certificate{}, err
	}
	item := &leafCacheItem{sni: name, cert: cert, notAfter: notAfter, generation: snap.generation}
	elem := ca.order.PushFront(item)
	ca.entries[name] = elem
	for len(ca.entries) > ca.maxCache {
		oldest := ca.order.Back()
		if oldest == nil {
			break
		}
		oldItem := oldest.Value.(*leafCacheItem)
		delete(ca.entries, oldItem.sni)
		ca.order.Remove(oldest)
	}
	return cert, nil
}

func (ca *CertAuthority) generateLeafLocked(snap *caSnapshot, sni string, now time.Time) (tls.Certificate, time.Time, error) {
	leafKey, err := ecdsa.GenerateKey(elliptic.P256(), rand.Reader)
	if err != nil {
		return tls.Certificate{}, time.Time{}, fmt.Errorf("generate leaf key: %w", err)
	}
	serialLimit := new(big.Int).Lsh(big.NewInt(1), 127)
	serial, err := rand.Int(rand.Reader, serialLimit)
	if err != nil {
		return tls.Certificate{}, time.Time{}, fmt.Errorf("generate serial number: %w", err)
	}
	if serial.Sign() == 0 {
		serial = big.NewInt(1)
	}

	notBefore := now.UTC().Add(-clockSkewBackdate)
	notAfter := notBefore.Add(leafValidity)
	if notAfter.After(snap.cert.NotAfter) {
		notAfter = snap.cert.NotAfter
	}
	if !notAfter.After(notBefore) || !notAfter.After(now) {
		return tls.Certificate{}, time.Time{}, fmt.Errorf("CA certificate expires too soon to issue a leaf certificate")
	}
	spki, err := x509.MarshalPKIXPublicKey(&leafKey.PublicKey)
	if err != nil {
		return tls.Certificate{}, time.Time{}, fmt.Errorf("marshal leaf public key: %w", err)
	}
	ski := sha256.Sum256(spki)

	var sigAlg x509.SignatureAlgorithm
	switch snap.signer.Public().(type) {
	case *rsa.PublicKey:
		sigAlg = x509.SHA256WithRSA
	case *ecdsa.PublicKey:
		sigAlg = x509.ECDSAWithSHA256
	default:
		return tls.Certificate{}, time.Time{}, fmt.Errorf("unsupported CA signer key type")
	}

	tmpl := &x509.Certificate{
		SerialNumber:          serial,
		Subject:               pkix.Name{CommonName: sni},
		NotBefore:             notBefore,
		NotAfter:              notAfter,
		KeyUsage:              x509.KeyUsageDigitalSignature | x509.KeyUsageKeyEncipherment,
		ExtKeyUsage:           []x509.ExtKeyUsage{x509.ExtKeyUsageServerAuth},
		BasicConstraintsValid: true,
		IsCA:                  false,
		DNSNames:              []string{sni},
		AuthorityKeyId:        snap.cert.SubjectKeyId,
		SubjectKeyId:          ski[:20],
		SignatureAlgorithm:    sigAlg,
	}
	der, err := x509.CreateCertificate(rand.Reader, tmpl, snap.cert, &leafKey.PublicKey, snap.signer)
	if err != nil {
		return tls.Certificate{}, time.Time{}, fmt.Errorf("sign leaf certificate: %w", err)
	}
	parsed, err := x509.ParseCertificate(der)
	if err != nil {
		return tls.Certificate{}, time.Time{}, fmt.Errorf("parse issued leaf certificate: %w", err)
	}
	if err := parsed.CheckSignatureFrom(snap.cert); err != nil {
		return tls.Certificate{}, time.Time{}, fmt.Errorf("verify issued leaf signature: %w", err)
	}
	cert := tls.Certificate{
		Certificate: [][]byte{der},
		PrivateKey:  leafKey,
		Leaf:        parsed,
	}
	return cert, parsed.NotAfter, nil
}
