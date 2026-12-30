package main

import (
	"bytes"
	"crypto/ed25519"
	"encoding/base64"
	"encoding/json"
	"io"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"testing"

	"golang.org/x/crypto/bcrypt"
	"org.eblocker/eblocker-license-server/internal/license"
)

func TestInitCreatesConfigKeyAndRefusesOverwrite(t *testing.T) {
	stateDir := filepath.Join(t.TempDir(), "state")
	const password = "initial-test-admin-password"

	var stdout bytes.Buffer
	if err := runInit([]string{"--state-dir", stateDir, "--admin-password-stdin"}, strings.NewReader(password+"\n"), &stdout); err != nil {
		t.Fatalf("first init failed: %v", err)
	}
	if stdout.Len() != 0 {
		t.Fatalf("init with --admin-password-stdin wrote to stdout: %q", stdout.String())
	}

	configPath := filepath.Join(stateDir, "config.json")
	keyPath := filepath.Join(stateDir, "keys", "developer-signing.key")
	pubPath := filepath.Join(stateDir, "developer-signing-public.pem")

	assertMode(t, stateDir, 0o700)
	assertMode(t, filepath.Join(stateDir, "keys"), 0o700)
	assertMode(t, configPath, 0o600)
	assertMode(t, keyPath, 0o600)
	if info, err := os.Stat(pubPath); err != nil {
		t.Fatalf("stat public key: %v", err)
	} else if info.Mode().Perm() != 0o600 && info.Mode().Perm() != 0o644 {
		t.Fatalf("public key mode = %o, want 0600 or 0644", info.Mode().Perm())
	}

	cfg, err := license.LoadConfig(configPath)
	if err != nil {
		t.Fatalf("LoadConfig: %v", err)
	}
	if cfg.RotationSeconds != 60 {
		t.Fatalf("RotationSeconds = %d, want 60", cfg.RotationSeconds)
	}
	if cfg.StandardLicense.ProductID != "FAMLFT" {
		t.Fatalf("ProductID = %q, want FAMLFT", cfg.StandardLicense.ProductID)
	}
	if cfg.AdminPasswordHash == password {
		t.Fatal("AdminPasswordHash stores the plaintext password")
	}
	if err := bcrypt.CompareHashAndPassword([]byte(cfg.AdminPasswordHash), []byte(password)); err != nil {
		t.Fatalf("bcrypt compare: %v", err)
	}
	secret, err := base64.StdEncoding.DecodeString(cfg.RotationSecret)
	if err != nil {
		t.Fatalf("decode rotation secret: %v", err)
	}
	if len(secret) != 32 {
		t.Fatalf("rotation secret length = %d, want 32", len(secret))
	}

	priv, err := license.LoadSigningKey(keyPath)
	if err != nil {
		t.Fatalf("LoadSigningKey: %v", err)
	}
	pubBytes, err := os.ReadFile(pubPath)
	if err != nil {
		t.Fatalf("read public key: %v", err)
	}
	pub, err := license.DecodePublicKeyPEM(pubBytes)
	if err != nil {
		t.Fatalf("DecodePublicKeyPEM: %v", err)
	}
	if !bytes.Equal(pub, priv.Public().(ed25519.PublicKey)) {
		t.Fatal("public key PEM does not match the generated signing key")
	}

	before := map[string][]byte{}
	for _, p := range []string{configPath, keyPath, pubPath} {
		data, err := os.ReadFile(p)
		if err != nil {
			t.Fatalf("read %s: %v", p, err)
		}
		before[p] = data
	}

	var secondOut bytes.Buffer
	err = runInit([]string{"--state-dir", stateDir, "--admin-password-stdin"}, strings.NewReader("second-test-password\n"), &secondOut)
	if err == nil {
		t.Fatal("second init succeeded, want overwrite error")
	}
	if secondOut.Len() != 0 {
		t.Fatalf("second init wrote to stdout: %q", secondOut.String())
	}
	for p, want := range before {
		got, err := os.ReadFile(p)
		if err != nil {
			t.Fatalf("read %s after second init: %v", p, err)
		}
		if !bytes.Equal(got, want) {
			t.Fatalf("%s changed after refused second init", p)
		}
	}

	output := stdout.String() + secondOut.String()
	for name, secret := range map[string]string{
		"password":        password,
		"password hash":   cfg.AdminPasswordHash,
		"rotation secret": cfg.RotationSecret,
	} {
		if strings.Contains(output, secret) {
			t.Fatalf("init output contains %s", name)
		}
	}
}

func TestInitPrintsGeneratedPasswordOnce(t *testing.T) {
	stateDir := filepath.Join(t.TempDir(), "state")
	var stdout bytes.Buffer
	if err := runInit([]string{"--state-dir", stateDir, "--rotation-seconds", "90"}, strings.NewReader(""), &stdout); err != nil {
		t.Fatalf("init failed: %v", err)
	}

	output := stdout.String()
	const prefix = "Admin password (shown once): "
	idx := strings.Index(output, prefix)
	if idx < 0 {
		t.Fatalf("init output missing generated password line: %q", output)
	}
	rest := output[idx+len(prefix):]
	line, _, _ := strings.Cut(rest, "\n")
	if line == "" {
		t.Fatal("generated password is empty")
	}
	if strings.Count(output, line) != 1 {
		t.Fatalf("generated password appears more than once in output")
	}

	cfg, err := license.LoadConfig(filepath.Join(stateDir, "config.json"))
	if err != nil {
		t.Fatalf("LoadConfig: %v", err)
	}
	if cfg.RotationSeconds != 90 {
		t.Fatalf("RotationSeconds = %d, want 90", cfg.RotationSeconds)
	}
	if err := bcrypt.CompareHashAndPassword([]byte(cfg.AdminPasswordHash), []byte(line)); err != nil {
		t.Fatalf("generated password does not match hash: %v", err)
	}
	if strings.Contains(output, cfg.RotationSecret) || strings.Contains(output, cfg.AdminPasswordHash) {
		t.Fatal("init output leaks config secrets")
	}
	keyBytes, err := os.ReadFile(filepath.Join(stateDir, "keys", "developer-signing.key"))
	if err != nil {
		t.Fatalf("read signing key: %v", err)
	}
	if bytes.Contains(stdout.Bytes(), keyBytes) {
		t.Fatal("init output leaks signing key material")
	}
}

func TestRunRequiresExistingKey(t *testing.T) {
	stateDir := t.TempDir()
	cfg := license.DefaultConfig()
	cfg.AdminPasswordHash = "$2a$10$0123456789012345678901234567890123456789012345678901"
	cfg.RotationSecret = base64.StdEncoding.EncodeToString(bytes.Repeat([]byte{7}, 32))
	if err := license.SaveConfig(filepath.Join(stateDir, "config.json"), cfg); err != nil {
		t.Fatalf("SaveConfig: %v", err)
	}

	err := runServer([]string{"--listen", "127.0.0.1:0", "--state-dir", stateDir, "--base-path", "/license"}, io.Discard)
	if err == nil {
		t.Fatal("runServer succeeded without an existing signing key")
	}
	if !strings.Contains(err.Error(), "setup-server.sh --init") {
		t.Fatalf("error %q does not mention setup-server.sh --init", err)
	}
	if _, statErr := os.Stat(filepath.Join(stateDir, "keys", "developer-signing.key")); !os.IsNotExist(statErr) {
		t.Fatalf("runServer must not create a signing key (stat err = %v)", statErr)
	}
}

func TestRunRequiresExistingConfig(t *testing.T) {
	stateDir := t.TempDir()
	err := runServer([]string{"--listen", "127.0.0.1:0", "--state-dir", stateDir}, io.Discard)
	if err == nil {
		t.Fatal("runServer succeeded without a config file")
	}
	if !strings.Contains(err.Error(), "setup-server.sh --init") {
		t.Fatalf("error %q does not mention setup-server.sh --init", err)
	}
}

func TestDefaultFlags(t *testing.T) {
	opts, err := parseServerOptions(nil)
	if err != nil {
		t.Fatalf("parseServerOptions: %v", err)
	}
	if opts.listen != ":8080" {
		t.Fatalf("listen = %q, want :8080", opts.listen)
	}
	if opts.basePath != "/license" {
		t.Fatalf("base-path = %q, want /license", opts.basePath)
	}
	if opts.stateDir != "/var/lib/eblocker-license" {
		t.Fatalf("state-dir = %q, want /var/lib/eblocker-license", opts.stateDir)
	}
	if opts.trustedProxies != "10.0.17.138" {
		t.Fatalf("trusted-proxies = %q, want 10.0.17.138", opts.trustedProxies)
	}

	initOpts, err := parseInitOptions([]string{"--state-dir", "/tmp/x"})
	if err != nil {
		t.Fatalf("parseInitOptions: %v", err)
	}
	if initOpts.stateDir != "/tmp/x" || initOpts.rotationSeconds != 60 || initOpts.adminPasswordStdin {
		t.Fatalf("unexpected init options: %+v", initOpts)
	}
}

func TestHandlerRoutes(t *testing.T) {
	stateDir := filepath.Join(t.TempDir(), "state")
	var stdout bytes.Buffer
	if err := runInit([]string{"--state-dir", stateDir, "--admin-password-stdin"}, strings.NewReader("handler-test-password\n"), &stdout); err != nil {
		t.Fatalf("init failed: %v", err)
	}
	handler, err := buildHandler(stateDir, "/license", []string{"10.0.17.138"})
	if err != nil {
		t.Fatalf("buildHandler: %v", err)
	}

	rec := httptest.NewRecorder()
	handler.ServeHTTP(rec, httptest.NewRequest(http.MethodGet, "/license/healthz", nil))
	if rec.Code != http.StatusOK {
		t.Fatalf("healthz status = %d, want 200", rec.Code)
	}
	var health map[string]string
	if err := json.Unmarshal(rec.Body.Bytes(), &health); err != nil {
		t.Fatalf("healthz JSON: %v", err)
	}
	if health["status"] != "ok" {
		t.Fatalf("healthz status field = %q, want ok", health["status"])
	}

	rec = httptest.NewRecorder()
	handler.ServeHTTP(rec, httptest.NewRequest(http.MethodGet, "/license/", nil))
	if rec.Code != http.StatusFound {
		t.Fatalf("admin landing status = %d, want 302 (body %q)", rec.Code, rec.Body.String())
	}
	if location := rec.Header().Get("Location"); location != "/license/admin" {
		t.Fatalf("admin landing Location = %q, want /license/admin", location)
	}
	if got := rec.Header().Get("Cache-Control"); got != "no-store" {
		t.Fatalf("admin landing Cache-Control = %q, want no-store", got)
	}

	rec = httptest.NewRecorder()
	handler.ServeHTTP(rec, httptest.NewRequest(http.MethodGet, "/license/admin", nil))
	if rec.Code != http.StatusOK {
		t.Fatalf("admin status = %d, want 200", rec.Code)
	}
	if !strings.Contains(rec.Body.String(), `action="/license/admin/login"`) {
		t.Fatal("admin page does not render the login form")
	}

	rec = httptest.NewRecorder()
	handler.ServeHTTP(rec, httptest.NewRequest(http.MethodGet, "/license/does-not-exist", nil))
	if rec.Code != http.StatusNotFound {
		t.Fatalf("unknown path status = %d, want 404", rec.Code)
	}

	rec = httptest.NewRecorder()
	req := httptest.NewRequest(http.MethodPost, "/license/api/v1/developer/activate", strings.NewReader(`{"key":"","deviceId":""}`))
	handler.ServeHTTP(rec, req)
	if rec.Code != http.StatusBadRequest {
		t.Fatalf("activate with invalid body status = %d, want 400", rec.Code)
	}
}

func assertMode(t *testing.T, path string, want os.FileMode) {
	t.Helper()
	info, err := os.Stat(path)
	if err != nil {
		t.Fatalf("stat %s: %v", path, err)
	}
	if info.Mode().Perm() != want {
		t.Fatalf("%s mode = %o, want %o", path, info.Mode().Perm(), want)
	}
}
