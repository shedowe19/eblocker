package main

import (
	"crypto/rand"
	"crypto/rsa"
	"crypto/x509"
	"crypto/x509/pkix"
	"encoding/pem"
	"fmt"
	"math/big"
	"os"
	"path/filepath"
	"testing"
	"time"
)

type testCA struct {
	cert     *x509.Certificate
	key      *rsa.PrivateKey
	certPEM  []byte
	keyPEM   []byte
	certFile string
	keyFile  string
}

func newTestCA(t *testing.T, notAfter time.Time, commonName string) *testCA {
	t.Helper()
	key, err := rsa.GenerateKey(rand.Reader, 2048)
	if err != nil {
		t.Fatalf("generate RSA CA key: %v", err)
	}
	serial, err := rand.Int(rand.Reader, new(big.Int).Lsh(big.NewInt(1), 120))
	if err != nil {
		t.Fatalf("generate serial: %v", err)
	}
	if serial.Sign() == 0 {
		serial = big.NewInt(1)
	}
	now := time.Now().UTC()
	tmpl := &x509.Certificate{
		SerialNumber:          serial,
		Subject:               pkix.Name{CommonName: commonName, Organization: []string{"eBlocker Test"}},
		NotBefore:             now.Add(-time.Hour),
		NotAfter:              notAfter,
		KeyUsage:              x509.KeyUsageCertSign | x509.KeyUsageCRLSign | x509.KeyUsageDigitalSignature,
		BasicConstraintsValid: true,
		IsCA:                  true,
		MaxPathLen:            1,
		SubjectKeyId:          []byte{1, 2, 3, 4, 5, 6, 7, 8},
	}
	der, err := x509.CreateCertificate(rand.Reader, tmpl, tmpl, &key.PublicKey, key)
	if err != nil {
		t.Fatalf("create CA certificate: %v", err)
	}
	cert, err := x509.ParseCertificate(der)
	if err != nil {
		t.Fatalf("parse CA certificate: %v", err)
	}
	certPEM := pem.EncodeToMemory(&pem.Block{Type: "CERTIFICATE", Bytes: der})
	keyPEM := pem.EncodeToMemory(&pem.Block{Type: "RSA PRIVATE KEY", Bytes: x509.MarshalPKCS1PrivateKey(key)})
	dir := t.TempDir()
	certFile := filepath.Join(dir, "ca.cert")
	keyFile := filepath.Join(dir, "ca.key")
	if err := os.WriteFile(certFile, certPEM, 0o600); err != nil {
		t.Fatalf("write CA cert: %v", err)
	}
	if err := os.WriteFile(keyFile, keyPEM, 0o600); err != nil {
		t.Fatalf("write CA key: %v", err)
	}
	return &testCA{
		cert:     cert,
		key:      key,
		certPEM:  certPEM,
		keyPEM:   keyPEM,
		certFile: certFile,
		keyFile:  keyFile,
	}
}

func (c *testCA) write(t *testing.T) {
	t.Helper()
	if err := os.WriteFile(c.certFile, c.certPEM, 0o600); err != nil {
		t.Fatalf("write CA cert: %v", err)
	}
	if err := os.WriteFile(c.keyFile, c.keyPEM, 0o600); err != nil {
		t.Fatalf("write CA key: %v", err)
	}
}

func (c *testCA) pool(t *testing.T) *x509.CertPool {
	t.Helper()
	pool := x509.NewCertPool()
	if !pool.AppendCertsFromPEM(c.certPEM) {
		t.Fatal("failed to add test CA to pool")
	}
	return pool
}

func nextTestCA(t *testing.T, old *testCA, notAfter time.Time, commonName string) *testCA {
	t.Helper()
	next := newTestCA(t, notAfter, commonName)
	next.certFile = old.certFile
	next.keyFile = old.keyFile
	return next
}

func bumpMtime(t *testing.T, paths ...string) {
	t.Helper()
	stamp := time.Now().Add(5 * time.Second)
	for _, p := range paths {
		if err := os.Chtimes(p, stamp, stamp); err != nil {
			t.Fatalf("chtimes %s: %v", p, err)
		}
		stamp = stamp.Add(time.Second)
	}
}

func serialString(cert *x509.Certificate) string {
	if cert == nil || cert.SerialNumber == nil {
		return "<nil>"
	}
	return fmt.Sprintf("%x", cert.SerialNumber)
}
