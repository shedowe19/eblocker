package main

import (
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/x509"
	"os"
	"sync"
	"testing"
	"time"
)

func TestLeafForSNIGeneratesValidEphemeralCertificate(t *testing.T) {
	ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "eBlocker Test CA")
	authority, err := NewCertAuthority(ca.certFile, ca.keyFile, 16)
	if err != nil {
		t.Fatalf("NewCertAuthority: %v", err)
	}

	leaf, err := authority.LeafForSNI("www.example.test")
	if err != nil {
		t.Fatalf("LeafForSNI: %v", err)
	}
	if len(leaf.Certificate) == 0 || leaf.Leaf == nil {
		t.Fatal("expected parsed leaf certificate")
	}
	parsed := leaf.Leaf
	if parsed.Subject.CommonName != "www.example.test" {
		t.Fatalf("CN = %q", parsed.Subject.CommonName)
	}
	if len(parsed.DNSNames) != 1 || parsed.DNSNames[0] != "www.example.test" {
		t.Fatalf("DNSNames = %v", parsed.DNSNames)
	}
	if parsed.IsCA {
		t.Fatal("leaf must not be a CA")
	}
	if !parsed.BasicConstraintsValid {
		t.Fatal("leaf basic constraints must be valid")
	}
	if parsed.KeyUsage&x509.KeyUsageDigitalSignature == 0 {
		t.Fatal("leaf misses DigitalSignature key usage")
	}
	if parsed.KeyUsage&x509.KeyUsageKeyEncipherment == 0 {
		t.Fatal("leaf misses KeyEncipherment key usage")
	}
	if len(parsed.ExtKeyUsage) != 1 || parsed.ExtKeyUsage[0] != x509.ExtKeyUsageServerAuth {
		t.Fatalf("ExtKeyUsage = %v", parsed.ExtKeyUsage)
	}
	if len(parsed.UnknownExtKeyUsage) != 0 {
		t.Fatalf("unexpected unknown EKU: %v", parsed.UnknownExtKeyUsage)
	}
	if _, ok := leaf.PrivateKey.(*ecdsa.PrivateKey); !ok {
		t.Fatalf("leaf private key type = %T, want *ecdsa.PrivateKey", leaf.PrivateKey)
	} else if leaf.PrivateKey.(*ecdsa.PrivateKey).Curve != elliptic.P256() {
		t.Fatal("leaf key must use P-256")
	}
	if parsed.SerialNumber == nil || parsed.SerialNumber.Sign() <= 0 {
		t.Fatal("serial number must be positive")
	}
	if err := parsed.CheckSignatureFrom(ca.cert); err != nil {
		t.Fatalf("leaf not signed by CA: %v", err)
	}
	if err := parsed.VerifyHostname("www.example.test"); err != nil {
		t.Fatalf("leaf does not verify for SNI: %v", err)
	}
	if err := parsed.VerifyHostname("other.example.test"); err == nil {
		t.Fatal("leaf unexpectedly verifies for another host")
	}
	if parsed.NotBefore.After(time.Now()) {
		t.Fatalf("NotBefore %v is in the future", parsed.NotBefore)
	}
	validity := parsed.NotAfter.Sub(parsed.NotBefore)
	if validity > 30*24*time.Hour {
		t.Fatalf("validity %v exceeds 30 days", validity)
	}
	if parsed.NotAfter.After(ca.cert.NotAfter) {
		t.Fatalf("NotAfter %v exceeds CA NotAfter %v", parsed.NotAfter, ca.cert.NotAfter)
	}
}

func TestLeafForSNIClampedToCANotAfter(t *testing.T) {
	ca := newTestCA(t, time.Now().Add(2*time.Hour), "Short Lived CA")
	authority, err := NewCertAuthority(ca.certFile, ca.keyFile, 16)
	if err != nil {
		t.Fatalf("NewCertAuthority: %v", err)
	}
	leaf, err := authority.LeafForSNI("short.example.test")
	if err != nil {
		t.Fatalf("LeafForSNI: %v", err)
	}
	if leaf.Leaf.NotAfter.After(ca.cert.NotAfter) {
		t.Fatalf("NotAfter %v > CA NotAfter %v", leaf.Leaf.NotAfter, ca.cert.NotAfter)
	}
}

func TestLeafForSNICachesAtomicallyPerName(t *testing.T) {
	ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "Cache Test CA")
	authority, err := NewCertAuthority(ca.certFile, ca.keyFile, 2)
	if err != nil {
		t.Fatalf("NewCertAuthority: %v", err)
	}
	first, err := authority.LeafForSNI("a.example.test")
	if err != nil {
		t.Fatalf("first LeafForSNI: %v", err)
	}
	second, err := authority.LeafForSNI("a.example.test")
	if err != nil {
		t.Fatalf("second LeafForSNI: %v", err)
	}
	if serialString(first.Leaf) != serialString(second.Leaf) {
		t.Fatal("expected cached certificate to be reused")
	}
	other, err := authority.LeafForSNI("b.example.test")
	if err != nil {
		t.Fatalf("other LeafForSNI: %v", err)
	}
	if serialString(other.Leaf) == serialString(first.Leaf) {
		t.Fatal("different SNIs must have distinct serial numbers")
	}
	// Touch a.example.test so b.example.test becomes the least recently used entry.
	if _, err := authority.LeafForSNI("a.example.test"); err != nil {
		t.Fatalf("touch a LeafForSNI: %v", err)
	}
	if _, err := authority.LeafForSNI("c.example.test"); err != nil {
		t.Fatalf("c LeafForSNI: %v", err)
	}
	evicted, err := authority.LeafForSNI("b.example.test")
	if err != nil {
		t.Fatalf("evicted LeafForSNI: %v", err)
	}
	if serialString(evicted.Leaf) == serialString(other.Leaf) {
		t.Fatal("expected least recently used entry to be evicted and regenerated")
	}
}

func TestLeafForSNIReloadsCAOnMtimeChange(t *testing.T) {
	ca1 := newTestCA(t, time.Now().Add(90*24*time.Hour), "CA One")
	authority, err := NewCertAuthority(ca1.certFile, ca1.keyFile, 16)
	if err != nil {
		t.Fatalf("NewCertAuthority: %v", err)
	}
	before, err := authority.LeafForSNI("reload.example.test")
	if err != nil {
		t.Fatalf("LeafForSNI before reload: %v", err)
	}
	if err := before.Leaf.CheckSignatureFrom(ca1.cert); err != nil {
		t.Fatalf("before cert not signed by CA1: %v", err)
	}

	ca2 := nextTestCA(t, ca1, time.Now().Add(120*24*time.Hour), "CA Two")
	ca2.write(t)
	bumpMtime(t, ca2.certFile, ca2.keyFile)

	after, err := authority.LeafForSNI("reload.example.test")
	if err != nil {
		t.Fatalf("LeafForSNI after reload: %v", err)
	}
	if serialString(before.Leaf) == serialString(after.Leaf) {
		t.Fatal("expected cached leaf to be replaced after CA change")
	}
	if err := after.Leaf.CheckSignatureFrom(ca2.cert); err != nil {
		t.Fatalf("after cert not signed by CA2: %v", err)
	}
	if err := after.Leaf.CheckSignatureFrom(ca1.cert); err == nil {
		t.Fatal("after cert unexpectedly still verifies with CA1")
	}
}

func TestLeafForSNIFailsClosedOnInvalidReload(t *testing.T) {
	ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "CA Valid")
	authority, err := NewCertAuthority(ca.certFile, ca.keyFile, 16)
	if err != nil {
		t.Fatalf("NewCertAuthority: %v", err)
	}
	if _, err := authority.LeafForSNI("before.example.test"); err != nil {
		t.Fatalf("LeafForSNI: %v", err)
	}
	if err := os.WriteFile(ca.keyFile, []byte("not a key"), 0o600); err != nil {
		t.Fatalf("overwrite key: %v", err)
	}
	bumpMtime(t, ca.keyFile)
	if _, err := authority.LeafForSNI("before.example.test"); err == nil {
		t.Fatal("expected error after invalid CA reload (must not serve stale cert)")
	}
}

func TestCertAuthorityRejectsInvalidCAFiles(t *testing.T) {
	valid := newTestCA(t, time.Now().Add(90*24*time.Hour), "CA Valid")

	t.Run("missing files", func(t *testing.T) {
		if _, err := NewCertAuthority("/nonexistent/ca.cert", "/nonexistent/ca.key", 8); err == nil {
			t.Fatal("expected error for missing files")
		}
	})
	t.Run("mismatched key", func(t *testing.T) {
		other := newTestCA(t, time.Now().Add(90*24*time.Hour), "CA Other")
		if err := os.WriteFile(valid.keyFile, other.keyPEM, 0o600); err != nil {
			t.Fatal(err)
		}
		if _, err := NewCertAuthority(valid.certFile, valid.keyFile, 8); err == nil {
			t.Fatal("expected error for mismatched CA key")
		}
	})
	t.Run("not a CA", func(t *testing.T) {
		ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "Leaf CA")
		authority, err := NewCertAuthority(ca.certFile, ca.keyFile, 8)
		if err != nil {
			t.Fatal(err)
		}
		leaf, err := authority.LeafForSNI("notca.example.test")
		if err != nil {
			t.Fatal(err)
		}
		keyPEM, err := marshalPrivateKeyForTest(leaf.PrivateKey)
		if err != nil {
			t.Fatal(err)
		}
		certPath := ca.certFile + ".leaf"
		keyPath := ca.keyFile + ".leaf"
		if err := os.WriteFile(certPath, pemEncodeCert(leaf.Certificate[0]), 0o600); err != nil {
			t.Fatal(err)
		}
		if err := os.WriteFile(keyPath, keyPEM, 0o600); err != nil {
			t.Fatal(err)
		}
		if _, err := NewCertAuthority(certPath, keyPath, 8); err == nil {
			t.Fatal("expected error for non-CA certificate")
		}
	})
	t.Run("expired CA", func(t *testing.T) {
		ca := newTestCA(t, time.Now().Add(-time.Hour), "Expired CA")
		if _, err := NewCertAuthority(ca.certFile, ca.keyFile, 8); err == nil {
			t.Fatal("expected error for expired CA")
		}
	})
	t.Run("garbage key", func(t *testing.T) {
		if err := os.WriteFile(valid.keyFile, []byte("garbage"), 0o600); err != nil {
			t.Fatal(err)
		}
		if _, err := NewCertAuthority(valid.certFile, valid.keyFile, 8); err == nil {
			t.Fatal("expected error for garbage key")
		}
	})
}

func TestLeafForSNIRejectsInvalidNames(t *testing.T) {
	ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "CA Valid")
	authority, err := NewCertAuthority(ca.certFile, ca.keyFile, 8)
	if err != nil {
		t.Fatal(err)
	}
	for _, name := range []string{"", "127.0.0.1", "::1", "[::1]", "bad_host.example", "-bad.example", "bad..example", "example.com:443"} {
		if _, err := authority.LeafForSNI(name); err == nil {
			t.Errorf("LeafForSNI(%q) unexpectedly succeeded", name)
		}
	}
}

func TestLeafForSNIConcurrentAccessIsSafe(t *testing.T) {
	ca := newTestCA(t, time.Now().Add(90*24*time.Hour), "Concurrent CA")
	authority, err := NewCertAuthority(ca.certFile, ca.keyFile, 8)
	if err != nil {
		t.Fatalf("NewCertAuthority: %v", err)
	}
	names := []string{"a.example.test", "b.example.test", "c.example.test", "d.example.test"}
	var wg sync.WaitGroup
	errCh := make(chan error, 64)
	for i := 0; i < 16; i++ {
		wg.Add(1)
		go func(i int) {
			defer wg.Done()
			for j := 0; j < 25; j++ {
				name := names[(i+j)%len(names)]
				leaf, err := authority.LeafForSNI(name)
				if err != nil {
					errCh <- err
					return
				}
				if leaf.Leaf == nil || leaf.Leaf.Subject.CommonName != name {
					errCh <- os.ErrInvalid
					return
				}
				if err := leaf.Leaf.CheckSignatureFrom(ca.cert); err != nil {
					errCh <- err
					return
				}
			}
		}(i)
	}
	wg.Wait()
	close(errCh)
	for err := range errCh {
		t.Fatalf("concurrent LeafForSNI: %v", err)
	}
}

func pemEncodeCert(der []byte) []byte {
	block := pemBlock("CERTIFICATE", der)
	return block
}
