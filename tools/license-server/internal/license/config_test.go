package license

import (
	"bytes"
	"crypto/ed25519"
	"encoding/json"
	"encoding/pem"
	"os"
	"path/filepath"
	"reflect"
	"strings"
	"testing"
)

func TestDefaultConfig(t *testing.T) {
	cfg := DefaultConfig()
	if cfg == nil {
		t.Fatal("DefaultConfig returned nil")
	}
	if cfg.RotationSeconds != 60 {
		t.Fatalf("RotationSeconds = %d, want 60", cfg.RotationSeconds)
	}
	if cfg.StandardLicense.ProductID != "FAMLFT" {
		t.Fatalf("StandardLicense.ProductID = %q, want %q", cfg.StandardLicense.ProductID, "FAMLFT")
	}
	if cfg.StandardLicense.ProductName != "eBlocker Family Lifetime (Cube)" {
		t.Fatalf("StandardLicense.ProductName = %q, want %q", cfg.StandardLicense.ProductName, "eBlocker Family Lifetime (Cube)")
	}
	if got := strings.Join(cfg.StandardLicense.Features, ","); got != "WOL,BAS,PRO,FAM" {
		t.Fatalf("StandardLicense.Features = %v (joined %q), want WOL,BAS,PRO,FAM", cfg.StandardLicense.Features, got)
	}
}

func TestSaveLoadConfigRoundtrip(t *testing.T) {
	dir := t.TempDir()
	path := filepath.Join(dir, "config.json")

	want := &Config{
		AdminPasswordHash: "$2a$10$abcdefghijklmnopqrstuuJ5m6Q4J5v3zXjLxY8pQ1w2e3r4t5y6",
		RotationSecret:    "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
		StandardLicense: StandardLicense{
			ProductID:   "FAMLFT",
			ProductName: "eBlocker Family Lifetime (Cube)",
			Features:    []string{"WOL", "BAS", "PRO", "FAM"},
		},
		RotationSeconds: 45,
	}

	if err := SaveConfig(path, want); err != nil {
		t.Fatalf("SaveConfig: %v", err)
	}

	info, err := os.Stat(path)
	if err != nil {
		t.Fatalf("stat config: %v", err)
	}
	if perm := info.Mode().Perm(); perm != 0o600 {
		t.Fatalf("config file permissions = %o, want 600", perm)
	}

	raw, err := os.ReadFile(path)
	if err != nil {
		t.Fatalf("read config: %v", err)
	}
	var decoded map[string]json.RawMessage
	if err := json.Unmarshal(raw, &decoded); err != nil {
		t.Fatalf("config is not valid JSON: %v", err)
	}
	for _, field := range []string{"adminPasswordHash", "rotationSecret", "standardLicense", "rotationSeconds"} {
		if _, ok := decoded[field]; !ok {
			t.Fatalf("config JSON missing field %q: %s", field, raw)
		}
	}
	var licenseFields map[string]json.RawMessage
	if err := json.Unmarshal(decoded["standardLicense"], &licenseFields); err != nil {
		t.Fatalf("unmarshal standardLicense: %v", err)
	}
	for _, field := range []string{"productId", "productName", "features"} {
		if _, ok := licenseFields[field]; !ok {
			t.Fatalf("standardLicense JSON missing field %q: %s", field, decoded["standardLicense"])
		}
	}

	got, err := LoadConfig(path)
	if err != nil {
		t.Fatalf("LoadConfig: %v", err)
	}
	if !reflect.DeepEqual(got, want) {
		t.Fatalf("LoadConfig = %+v, want %+v", got, want)
	}

	// Saving over an existing file must replace it atomically and keep 0600.
	want.RotationSeconds = 90
	if err := SaveConfig(path, want); err != nil {
		t.Fatalf("SaveConfig (overwrite): %v", err)
	}
	info, err = os.Stat(path)
	if err != nil {
		t.Fatalf("stat config after overwrite: %v", err)
	}
	if perm := info.Mode().Perm(); perm != 0o600 {
		t.Fatalf("config file permissions after overwrite = %o, want 600", perm)
	}
	got, err = LoadConfig(path)
	if err != nil {
		t.Fatalf("LoadConfig (overwrite): %v", err)
	}
	if !reflect.DeepEqual(got, want) {
		t.Fatalf("LoadConfig after overwrite = %+v, want %+v", got, want)
	}

	entries, err := os.ReadDir(dir)
	if err != nil {
		t.Fatalf("read dir: %v", err)
	}
	if len(entries) != 1 || entries[0].Name() != "config.json" {
		t.Fatalf("unexpected files in config dir: %v", entries)
	}
}

func TestLoadConfigErrors(t *testing.T) {
	dir := t.TempDir()
	if _, err := LoadConfig(filepath.Join(dir, "missing.json")); err == nil {
		t.Fatal("LoadConfig(missing) succeeded, want error")
	}
	bad := filepath.Join(dir, "bad.json")
	if err := os.WriteFile(bad, []byte("{not json"), 0o600); err != nil {
		t.Fatalf("write bad config: %v", err)
	}
	if _, err := LoadConfig(bad); err == nil {
		t.Fatal("LoadConfig(invalid JSON) succeeded, want error")
	}
}

func TestGenerateAndLoadSigningKey(t *testing.T) {
	dir := t.TempDir()
	path := filepath.Join(dir, "keys", "developer-signing.key")

	pub, err := GenerateSigningKey(path)
	if err != nil {
		t.Fatalf("GenerateSigningKey: %v", err)
	}
	if len(pub) != ed25519.PublicKeySize {
		t.Fatalf("public key length = %d, want %d", len(pub), ed25519.PublicKeySize)
	}

	info, err := os.Stat(path)
	if err != nil {
		t.Fatalf("stat signing key: %v", err)
	}
	if perm := info.Mode().Perm(); perm != 0o600 {
		t.Fatalf("signing key permissions = %o, want 600", perm)
	}
	seed, err := os.ReadFile(path)
	if err != nil {
		t.Fatalf("read signing key: %v", err)
	}
	if len(seed) != ed25519.SeedSize {
		t.Fatalf("signing key file length = %d, want %d", len(seed), ed25519.SeedSize)
	}

	priv, err := LoadSigningKey(path)
	if err != nil {
		t.Fatalf("LoadSigningKey: %v", err)
	}
	if len(priv) != ed25519.PrivateKeySize {
		t.Fatalf("private key length = %d, want %d", len(priv), ed25519.PrivateKeySize)
	}
	if !bytes.Equal(priv.Public().(ed25519.PublicKey), pub) {
		t.Fatal("loaded private key does not match generated public key")
	}

	// PEM roundtrip.
	pemBytes := EncodePublicKeyPEM(pub)
	block, rest := pem.Decode(pemBytes)
	if block == nil || block.Type != "PUBLIC KEY" {
		t.Fatalf("EncodePublicKeyPEM did not produce a PUBLIC KEY PEM block: %q", pemBytes)
	}
	if len(bytes.TrimSpace(rest)) != 0 {
		t.Fatalf("unexpected trailing data after PEM block: %q", rest)
	}
	decoded, err := DecodePublicKeyPEM(pemBytes)
	if err != nil {
		t.Fatalf("DecodePublicKeyPEM: %v", err)
	}
	if !bytes.Equal(decoded, pub) {
		t.Fatal("decoded public key differs from original")
	}
}

func TestGenerateSigningKeyRefusesOverwrite(t *testing.T) {
	dir := t.TempDir()
	path := filepath.Join(dir, "developer-signing.key")

	if _, err := GenerateSigningKey(path); err != nil {
		t.Fatalf("first GenerateSigningKey: %v", err)
	}
	before, err := os.ReadFile(path)
	if err != nil {
		t.Fatalf("read key: %v", err)
	}

	if _, err := GenerateSigningKey(path); err == nil {
		t.Fatal("second GenerateSigningKey succeeded, want error for existing file")
	}
	after, err := os.ReadFile(path)
	if err != nil {
		t.Fatalf("read key after refused overwrite: %v", err)
	}
	if !bytes.Equal(before, after) {
		t.Fatal("existing signing key was modified by refused GenerateSigningKey")
	}
}

func TestLoadSigningKeyRejectsBadLength(t *testing.T) {
	dir := t.TempDir()

	short := filepath.Join(dir, "short.key")
	if err := os.WriteFile(short, []byte("too short"), 0o600); err != nil {
		t.Fatalf("write short key: %v", err)
	}
	if _, err := LoadSigningKey(short); err == nil {
		t.Fatal("LoadSigningKey(short) succeeded, want error")
	}
	if _, err := LoadSigningKey(filepath.Join(dir, "missing.key")); err == nil {
		t.Fatal("LoadSigningKey(missing) succeeded, want error")
	}
}

func TestDecodePublicKeyPEMRejectsInvalidInput(t *testing.T) {
	otherPub, _ := newTestKeyPair(t)
	pemBytes := EncodePublicKeyPEM(otherPub)

	cases := []struct {
		name string
		data []byte
	}{
		{"empty", nil},
		{"garbage", []byte("not a pem block")},
		{"wrong block type", pem.EncodeToMemory(&pem.Block{Type: "PRIVATE KEY", Bytes: []byte("x")})},
		{"invalid DER", pem.EncodeToMemory(&pem.Block{Type: "PUBLIC KEY", Bytes: []byte("x")})},
		{"trailing garbage", append(append([]byte{}, pemBytes...), []byte("junk")...)},
	}
	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			if _, err := DecodePublicKeyPEM(tc.data); err == nil {
				t.Fatalf("DecodePublicKeyPEM(%q) succeeded, want error", tc.data)
			}
		})
	}
}
