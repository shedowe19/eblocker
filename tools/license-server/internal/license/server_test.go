package license

import (
	"crypto/ed25519"
	"encoding/base64"
	"encoding/hex"
	"encoding/json"
	"fmt"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"
)

const (
	testDeviceID        = "3f8a9c1e-5b2d-4e7f-9a10-8c6d7e5f4a3b"
	testActivatePath    = "/license/api/v1/developer/activate"
	testHealthPath      = "/license/healthz"
	testRotationSeconds = 60
)

func newActivationServer(t *testing.T, trustedProxies []string) (*Server, ed25519.PublicKey, []byte, *time.Time, http.Handler) {
	t.Helper()
	pub, priv := newTestKeyPair(t)
	secret := []byte("0123456789abcdef0123456789abcdef")
	cfg := DefaultConfig()
	cfg.RotationSecret = base64.StdEncoding.EncodeToString(secret)
	cfg.RotationSeconds = testRotationSeconds

	now := time.Date(2026, 12, 30, 12, 0, 15, 0, time.UTC)
	srv, err := NewServer(cfg, priv, trustedProxies, "/license")
	if err != nil {
		t.Fatalf("NewServer: %v", err)
	}
	srv.now = func() time.Time { return now }
	return srv, pub, secret, &now, srv.Handler()
}

func activationBody(key, deviceID, deviceName, appVersion string) string {
	body, err := json.Marshal(map[string]string{
		"key":        key,
		"deviceId":   deviceID,
		"deviceName": deviceName,
		"appVersion": appVersion,
	})
	if err != nil {
		panic(err)
	}
	return string(body)
}

func postActivate(t *testing.T, h http.Handler, remoteAddr, body string, headers map[string][]string) *httptest.ResponseRecorder {
	t.Helper()
	return doRequest(t, h, http.MethodPost, testActivatePath, remoteAddr, body, headers)
}

func doRequest(t *testing.T, h http.Handler, method, target, remoteAddr, body string, headers map[string][]string) *httptest.ResponseRecorder {
	t.Helper()
	req := httptest.NewRequest(method, target, strings.NewReader(body))
	req.RemoteAddr = remoteAddr
	if method == http.MethodPost {
		req.Header.Set("Content-Type", "application/json")
	}
	for k, values := range headers {
		for _, v := range values {
			req.Header.Add(k, v)
		}
	}
	rec := httptest.NewRecorder()
	h.ServeHTTP(rec, req)
	return rec
}

func decodeToken(t *testing.T, rec *httptest.ResponseRecorder) string {
	t.Helper()
	if rec.Code != http.StatusOK {
		t.Fatalf("status = %d, want 200 (body %q)", rec.Code, rec.Body.String())
	}
	if ct := rec.Header().Get("Content-Type"); !strings.HasPrefix(ct, "application/json") {
		t.Fatalf("Content-Type = %q, want application/json", ct)
	}
	var resp struct {
		Token string `json:"token"`
	}
	if err := json.Unmarshal(rec.Body.Bytes(), &resp); err != nil {
		t.Fatalf("decode response JSON: %v (body %q)", err, rec.Body.String())
	}
	if resp.Token == "" {
		t.Fatalf("response missing token: %q", rec.Body.String())
	}
	return resp.Token
}

func assertErrorResponse(t *testing.T, rec *httptest.ResponseRecorder, wantStatus int, wantError string) {
	t.Helper()
	if rec.Code != wantStatus {
		t.Fatalf("status = %d, want %d (body %q)", rec.Code, wantStatus, rec.Body.String())
	}
	if ct := rec.Header().Get("Content-Type"); !strings.HasPrefix(ct, "application/json") {
		t.Fatalf("Content-Type = %q, want application/json", ct)
	}
	var resp map[string]string
	if err := json.Unmarshal(rec.Body.Bytes(), &resp); err != nil {
		t.Fatalf("decode error response JSON: %v (body %q)", err, rec.Body.String())
	}
	if len(resp) != 1 || resp["error"] != wantError {
		t.Fatalf("error response = %v, want only error=%q", resp, wantError)
	}
}

func TestActivateCurrentKeyReturnsTokenVerifiableWithDeviceID(t *testing.T) {
	_, pub, secret, clock, h := newActivationServer(t, nil)
	key := CodeForStep(secret, StepAt(*clock, testRotationSeconds))

	rec := postActivate(t, h, "192.0.2.10:4321", activationBody(key, testDeviceID, "eBlocker Cube", "4.6.10"), nil)
	token := decodeToken(t, rec)
	if !strings.HasPrefix(token, TokenPrefix+".") {
		t.Fatalf("token %q does not start with %q", token, TokenPrefix+".")
	}

	claims, err := VerifyToken(pub, token)
	if err != nil {
		t.Fatalf("VerifyToken: %v", err)
	}
	if claims.DeviceID != testDeviceID {
		t.Fatalf("claims.DeviceID = %q, want %q", claims.DeviceID, testDeviceID)
	}
	if claims.Kid != "1" {
		t.Fatalf("claims.Kid = %q, want %q", claims.Kid, "1")
	}
	if claims.V != 1 {
		t.Fatalf("claims.V = %d, want 1", claims.V)
	}
	if claims.Iat != clock.Unix() {
		t.Fatalf("claims.Iat = %d, want %d", claims.Iat, clock.Unix())
	}
	jtiBytes, err := hex.DecodeString(claims.Jti)
	if err != nil {
		t.Fatalf("claims.Jti %q is not hex: %v", claims.Jti, err)
	}
	if len(jtiBytes) != 16 {
		t.Fatalf("decoded jti length = %d, want 16 bytes", len(jtiBytes))
	}

	// JTI must be random per activation and tokens must differ.
	second := decodeToken(t, postActivate(t, h, "192.0.2.10:4321", activationBody(key, testDeviceID, "", ""), nil))
	secondClaims, err := VerifyToken(pub, second)
	if err != nil {
		t.Fatalf("VerifyToken(second): %v", err)
	}
	if secondClaims.Jti == claims.Jti {
		t.Fatalf("two activations reused jti %q", claims.Jti)
	}
	if second == token {
		t.Fatal("two activations returned identical tokens")
	}
}

func TestActivateAcceptsDeviceHashFromEblockerOS(t *testing.T) {
	_, pub, secret, clock, h := newActivationServer(t, nil)
	deviceIDHash := "d35a7a5dd698ed5da649f787abab327c5c1adf5d6733c29071fe8532ac1e37c2"
	key := CodeForStep(secret, StepAt(*clock, testRotationSeconds))

	rec := postActivate(t, h, "192.0.2.13:4321", activationBody(key, deviceIDHash, "eBlocker VM", "4.6.10~dev20261230"), nil)
	token := decodeToken(t, rec)
	claims, err := VerifyToken(pub, token)
	if err != nil {
		t.Fatalf("VerifyToken: %v", err)
	}
	if claims.DeviceID != deviceIDHash {
		t.Fatalf("claims.DeviceID = %q, want %q", claims.DeviceID, deviceIDHash)
	}
}

func TestActivateAcceptsPreviousStepKey(t *testing.T) {
	_, pub, secret, clock, h := newActivationServer(t, nil)
	step := StepAt(*clock, testRotationSeconds)
	key := CodeForStep(secret, step-1)

	rec := postActivate(t, h, "192.0.2.11:4321", activationBody(key, testDeviceID, "Cube", "4.6.10"), nil)
	token := decodeToken(t, rec)
	claims, err := VerifyToken(pub, token)
	if err != nil {
		t.Fatalf("VerifyToken: %v", err)
	}
	if claims.DeviceID != testDeviceID {
		t.Fatalf("claims.DeviceID = %q, want %q", claims.DeviceID, testDeviceID)
	}
}

func TestActivateNormalizesKeyInput(t *testing.T) {
	_, _, secret, clock, h := newActivationServer(t, nil)
	key := CodeForStep(secret, StepAt(*clock, testRotationSeconds))

	rec := postActivate(t, h, "192.0.2.12:4321", activationBody(" \t"+strings.ToLower(key)+"\n ", testDeviceID, "", ""), nil)
	decodeToken(t, rec)
}

func TestActivateRejectsOldKeyAndBadDeviceID(t *testing.T) {
	validKeyFor := func(secret []byte, now time.Time) string {
		return CodeForStep(secret, StepAt(now, testRotationSeconds))
	}

	cases := []struct {
		name       string
		body       func(secret []byte, now time.Time) string
		wantStatus int
		wantError  string
	}{
		{
			name: "old key",
			body: func(secret []byte, now time.Time) string {
				old := CodeForStep(secret, StepAt(now, testRotationSeconds)-2)
				return activationBody(old, testDeviceID, "", "")
			},
			wantStatus: http.StatusBadRequest,
			wantError:  "invalid_key",
		},
		{
			name: "unknown key",
			body: func(secret []byte, now time.Time) string {
				return activationBody("ZZZZZZZZ", testDeviceID, "", "")
			},
			wantStatus: http.StatusBadRequest,
			wantError:  "invalid_key",
		},
		{
			name: "short key",
			body: func(secret []byte, now time.Time) string {
				return activationBody("ABC", testDeviceID, "", "")
			},
			wantStatus: http.StatusBadRequest,
			wantError:  "invalid_key",
		},
		{
			name: "bad device id format",
			body: func(secret []byte, now time.Time) string {
				return activationBody(validKeyFor(secret, now), "not-a-uuid", "", "")
			},
			wantStatus: http.StatusBadRequest,
			wantError:  "invalid_request",
		},
		{
			name: "empty device id",
			body: func(secret []byte, now time.Time) string {
				return activationBody(validKeyFor(secret, now), "", "", "")
			},
			wantStatus: http.StatusBadRequest,
			wantError:  "invalid_request",
		},
		{
			name: "device id too long",
			body: func(secret []byte, now time.Time) string {
				return activationBody(validKeyFor(secret, now), testDeviceID+"0", "", "")
			},
			wantStatus: http.StatusBadRequest,
			wantError:  "invalid_request",
		},
		{
			name: "device id non-hex",
			body: func(secret []byte, now time.Time) string {
				return activationBody(validKeyFor(secret, now), "zzzzzzzz-zzzz-zzzz-zzzz-zzzzzzzzzzzz", "", "")
			},
			wantStatus: http.StatusBadRequest,
			wantError:  "invalid_request",
		},
		{
			name: "missing key",
			body: func(secret []byte, now time.Time) string {
				return activationBody("", testDeviceID, "", "")
			},
			wantStatus: http.StatusBadRequest,
			wantError:  "invalid_request",
		},
		{
			name: "unknown JSON field",
			body: func(secret []byte, now time.Time) string {
				b, err := json.Marshal(map[string]string{
					"key":      validKeyFor(secret, now),
					"deviceId": testDeviceID,
					"extra":    "not-allowed",
				})
				if err != nil {
					t.Fatalf("marshal body: %v", err)
				}
				return string(b)
			},
			wantStatus: http.StatusBadRequest,
			wantError:  "invalid_request",
		},
		{
			name: "trailing JSON",
			body: func(secret []byte, now time.Time) string {
				return activationBody(validKeyFor(secret, now), testDeviceID, "", "") + `{"extra":true}`
			},
			wantStatus: http.StatusBadRequest,
			wantError:  "invalid_request",
		},
		{
			name: "malformed JSON",
			body: func(secret []byte, now time.Time) string {
				return "{"
			},
			wantStatus: http.StatusBadRequest,
			wantError:  "invalid_request",
		},
		{
			name: "empty body",
			body: func(secret []byte, now time.Time) string {
				return ""
			},
			wantStatus: http.StatusBadRequest,
			wantError:  "invalid_request",
		},
	}

	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			_, _, secret, clock, h := newActivationServer(t, nil)
			rec := postActivate(t, h, "192.0.2.20:4321", tc.body(secret, *clock), nil)
			assertErrorResponse(t, rec, tc.wantStatus, tc.wantError)
		})
	}
}

func TestActivateBodyLimitAndMethod(t *testing.T) {
	t.Run("body under 8 KiB accepted", func(t *testing.T) {
		_, _, secret, clock, h := newActivationServer(t, nil)
		key := CodeForStep(secret, StepAt(*clock, testRotationSeconds))
		base := activationBody(key, testDeviceID, "", "")
		padding := 8*1024 - len(base) - 64
		body := activationBody(key, testDeviceID, strings.Repeat("a", padding), "")
		if len(body) >= 8*1024 {
			t.Fatalf("test body length = %d, want < 8192", len(body))
		}
		decodeToken(t, postActivate(t, h, "192.0.2.30:4321", body, nil))
	})

	t.Run("body over 8 KiB rejected", func(t *testing.T) {
		_, _, secret, clock, h := newActivationServer(t, nil)
		key := CodeForStep(secret, StepAt(*clock, testRotationSeconds))
		body := activationBody(key, testDeviceID, strings.Repeat("a", 9*1024), "")
		if len(body) <= 8*1024 {
			t.Fatalf("test body length = %d, want > 8192", len(body))
		}
		rec := postActivate(t, h, "192.0.2.31:4321", body, nil)
		assertErrorResponse(t, rec, http.StatusBadRequest, "invalid_request")
	})

	t.Run("GET activate returns 405", func(t *testing.T) {
		_, _, _, _, h := newActivationServer(t, nil)
		rec := doRequest(t, h, http.MethodGet, testActivatePath, "192.0.2.32:4321", "", nil)
		if rec.Code != http.StatusMethodNotAllowed {
			t.Fatalf("GET activate status = %d, want 405 (body %q)", rec.Code, rec.Body.String())
		}
		if allow := rec.Header().Get("Allow"); !strings.Contains(allow, http.MethodPost) {
			t.Fatalf("GET activate Allow header = %q, want it to contain POST", allow)
		}
	})

	t.Run("POST healthz returns 405", func(t *testing.T) {
		_, _, _, _, h := newActivationServer(t, nil)
		rec := doRequest(t, h, http.MethodPost, testHealthPath, "192.0.2.33:4321", "", nil)
		if rec.Code != http.StatusMethodNotAllowed {
			t.Fatalf("POST healthz status = %d, want 405 (body %q)", rec.Code, rec.Body.String())
		}
	})
}

func TestRateLimitTenFailuresPerFiveMinutesPerClientIP(t *testing.T) {
	_, _, secret, clock, h := newActivationServer(t, nil)
	const ip1 = "198.51.100.1:1111"
	const ip2 = "198.51.100.2:2222"

	for i := 0; i < 10; i++ {
		rec := postActivate(t, h, ip1, activationBody("ZZZZZZZZ", testDeviceID, "", ""), nil)
		assertErrorResponse(t, rec, http.StatusBadRequest, "invalid_key")
	}

	validKey := func() string {
		return CodeForStep(secret, StepAt(*clock, testRotationSeconds))
	}

	// The 11th request from the same IP is rate limited even with a valid key.
	rec := postActivate(t, h, ip1, activationBody(validKey(), testDeviceID, "", ""), nil)
	assertErrorResponse(t, rec, http.StatusTooManyRequests, "rate_limited")

	// Another client IP has its own bucket.
	rec = postActivate(t, h, ip2, activationBody(validKey(), testDeviceID, "", ""), nil)
	decodeToken(t, rec)

	// Still blocked just before five minutes have elapsed.
	*clock = clock.Add(5*time.Minute - time.Second)
	rec = postActivate(t, h, ip1, activationBody(validKey(), testDeviceID, "", ""), nil)
	assertErrorResponse(t, rec, http.StatusTooManyRequests, "rate_limited")

	// The fixed window expires after five minutes.
	*clock = clock.Add(2 * time.Second)
	rec = postActivate(t, h, ip1, activationBody(validKey(), testDeviceID, "", ""), nil)
	decodeToken(t, rec)
}

func TestRateLimitUsesFixedWindow(t *testing.T) {
	_, _, secret, clock, h := newActivationServer(t, nil)
	const ip = "198.51.100.5:3333"

	for i := 0; i < 5; i++ {
		rec := postActivate(t, h, ip, activationBody("ZZZZZZZZ", testDeviceID, "", ""), nil)
		assertErrorResponse(t, rec, http.StatusBadRequest, "invalid_key")
	}
	*clock = clock.Add(4 * time.Minute)
	for i := 0; i < 5; i++ {
		rec := postActivate(t, h, ip, activationBody("ZZZZZZZZ", testDeviceID, "", ""), nil)
		assertErrorResponse(t, rec, http.StatusBadRequest, "invalid_key")
	}

	*clock = clock.Add(30 * time.Second)
	validKey := func() string {
		return CodeForStep(secret, StepAt(*clock, testRotationSeconds))
	}
	rec := postActivate(t, h, ip, activationBody(validKey(), testDeviceID, "", ""), nil)
	assertErrorResponse(t, rec, http.StatusTooManyRequests, "rate_limited")

	// The window started with the first failure, not the last one.
	*clock = clock.Add(31 * time.Second)
	rec = postActivate(t, h, ip, activationBody(validKey(), testDeviceID, "", ""), nil)
	decodeToken(t, rec)
}

func TestRateLimitIgnoresForwardedHeadersFromUntrustedPeer(t *testing.T) {
	_, _, secret, clock, h := newActivationServer(t, []string{"10.0.17.138"})
	const peer = "198.51.100.77:4000"

	for i := 0; i < 10; i++ {
		headers := map[string][]string{
			"X-Real-IP":       {"203.0.113." + itoa(i+1)},
			"X-Forwarded-For": {"203.0.113.200, 203.0.113." + itoa(i+1)},
		}
		rec := postActivate(t, h, peer, activationBody("ZZZZZZZZ", testDeviceID, "", ""), headers)
		assertErrorResponse(t, rec, http.StatusBadRequest, "invalid_key")
	}

	validKey := CodeForStep(secret, StepAt(*clock, testRotationSeconds))
	headers := map[string][]string{
		"X-Real-IP":       {"203.0.113.250"},
		"X-Forwarded-For": {"203.0.113.251"},
	}
	rec := postActivate(t, h, peer, activationBody(validKey, testDeviceID, "", ""), headers)
	assertErrorResponse(t, rec, http.StatusTooManyRequests, "rate_limited")

	// A different socket IP is not affected by the spoofed headers.
	rec = postActivate(t, h, "198.51.100.78:4001", activationBody(validKey, testDeviceID, "", ""), headers)
	decodeToken(t, rec)
}

func TestRateLimitUsesXRealIPFromTrustedProxy(t *testing.T) {
	t.Run("X-Real-IP", func(t *testing.T) {
		_, _, secret, clock, h := newActivationServer(t, []string{"10.0.17.138"})
		const proxy = "10.0.17.138:4100"
		headersFor := func(clientIP string) map[string][]string {
			return map[string][]string{"X-Real-IP": {clientIP}}
		}

		for i := 0; i < 10; i++ {
			rec := postActivate(t, h, proxy, activationBody("ZZZZZZZZ", testDeviceID, "", ""), headersFor("203.0.113.50"))
			assertErrorResponse(t, rec, http.StatusBadRequest, "invalid_key")
		}
		validKey := CodeForStep(secret, StepAt(*clock, testRotationSeconds))
		rec := postActivate(t, h, proxy, activationBody(validKey, testDeviceID, "", ""), headersFor("203.0.113.50"))
		assertErrorResponse(t, rec, http.StatusTooManyRequests, "rate_limited")

		// Same proxy, different real client IP: separate bucket.
		rec = postActivate(t, h, proxy, activationBody(validKey, testDeviceID, "", ""), headersFor("203.0.113.51"))
		decodeToken(t, rec)
	})

	t.Run("X-Forwarded-For rightmost entry", func(t *testing.T) {
		_, _, secret, clock, h := newActivationServer(t, []string{"10.0.17.138"})
		const proxy = "10.0.17.138:4101"
		headersFor := func(xff string) map[string][]string {
			return map[string][]string{"X-Forwarded-For": {xff}}
		}

		for i := 0; i < 10; i++ {
			rec := postActivate(t, h, proxy, activationBody("ZZZZZZZZ", testDeviceID, "", ""), headersFor("198.51.100.1, 203.0.113.60"))
			assertErrorResponse(t, rec, http.StatusBadRequest, "invalid_key")
		}
		validKey := CodeForStep(secret, StepAt(*clock, testRotationSeconds))
		// Spoofing the left side does not escape the rightmost-entry bucket.
		rec := postActivate(t, h, proxy, activationBody(validKey, testDeviceID, "", ""), headersFor("198.51.100.99, 203.0.113.60"))
		assertErrorResponse(t, rec, http.StatusTooManyRequests, "rate_limited")

		rec = postActivate(t, h, proxy, activationBody(validKey, testDeviceID, "", ""), headersFor("198.51.100.1, 203.0.113.61"))
		decodeToken(t, rec)
	})

	t.Run("X-Real-IP takes precedence over X-Forwarded-For", func(t *testing.T) {
		_, _, secret, clock, h := newActivationServer(t, []string{"10.0.17.138"})
		const proxy = "10.0.17.138:4102"
		headersFor := func(realIP, xff string) map[string][]string {
			return map[string][]string{
				"X-Real-IP":       {realIP},
				"X-Forwarded-For": {xff},
			}
		}

		for i := 0; i < 10; i++ {
			rec := postActivate(t, h, proxy, activationBody("ZZZZZZZZ", testDeviceID, "", ""), headersFor("203.0.113.80", "198.51.100."+itoa(i+1)))
			assertErrorResponse(t, rec, http.StatusBadRequest, "invalid_key")
		}
		validKey := CodeForStep(secret, StepAt(*clock, testRotationSeconds))
		rec := postActivate(t, h, proxy, activationBody(validKey, testDeviceID, "", ""), headersFor("203.0.113.80", "198.51.100.200"))
		assertErrorResponse(t, rec, http.StatusTooManyRequests, "rate_limited")

		rec = postActivate(t, h, proxy, activationBody(validKey, testDeviceID, "", ""), headersFor("203.0.113.81", "198.51.100.200"))
		decodeToken(t, rec)
	})

	t.Run("loopback peer is trusted", func(t *testing.T) {
		_, _, secret, clock, h := newActivationServer(t, nil)
		const peer = "127.0.0.1:4200"
		headersFor := func(clientIP string) map[string][]string {
			return map[string][]string{"X-Real-IP": {clientIP}}
		}

		for i := 0; i < 10; i++ {
			rec := postActivate(t, h, peer, activationBody("ZZZZZZZZ", testDeviceID, "", ""), headersFor("203.0.113.90"))
			assertErrorResponse(t, rec, http.StatusBadRequest, "invalid_key")
		}
		validKey := CodeForStep(secret, StepAt(*clock, testRotationSeconds))
		rec := postActivate(t, h, peer, activationBody(validKey, testDeviceID, "", ""), headersFor("203.0.113.90"))
		assertErrorResponse(t, rec, http.StatusTooManyRequests, "rate_limited")

		rec = postActivate(t, h, peer, activationBody(validKey, testDeviceID, "", ""), headersFor("203.0.113.91"))
		decodeToken(t, rec)
	})

	t.Run("invalid X-Real-IP falls back to X-Forwarded-For", func(t *testing.T) {
		_, _, secret, clock, h := newActivationServer(t, []string{"10.0.17.138"})
		const proxy = "10.0.17.138:4103"
		headersFor := func(xff string) map[string][]string {
			return map[string][]string{
				"X-Real-IP":       {"not-an-ip, 203.0.113.99"},
				"X-Forwarded-For": {xff},
			}
		}

		for i := 0; i < 10; i++ {
			rec := postActivate(t, h, proxy, activationBody("ZZZZZZZZ", testDeviceID, "", ""), headersFor("198.51.100.1, 203.0.113.95"))
			assertErrorResponse(t, rec, http.StatusBadRequest, "invalid_key")
		}
		validKey := CodeForStep(secret, StepAt(*clock, testRotationSeconds))
		rec := postActivate(t, h, proxy, activationBody(validKey, testDeviceID, "", ""), headersFor("198.51.100.2, 203.0.113.95"))
		assertErrorResponse(t, rec, http.StatusTooManyRequests, "rate_limited")

		rec = postActivate(t, h, proxy, activationBody(validKey, testDeviceID, "", ""), headersFor("198.51.100.2, 203.0.113.96"))
		decodeToken(t, rec)
	})
}

func TestHealthz(t *testing.T) {
	_, _, _, _, h := newActivationServer(t, nil)
	rec := doRequest(t, h, http.MethodGet, testHealthPath, "192.0.2.40:4321", "", nil)
	if rec.Code != http.StatusOK {
		t.Fatalf("GET healthz status = %d, want 200 (body %q)", rec.Code, rec.Body.String())
	}
	if ct := rec.Header().Get("Content-Type"); !strings.HasPrefix(ct, "application/json") {
		t.Fatalf("Content-Type = %q, want application/json", ct)
	}
	var resp map[string]string
	if err := json.Unmarshal(rec.Body.Bytes(), &resp); err != nil {
		t.Fatalf("decode healthz JSON: %v (body %q)", err, rec.Body.String())
	}
	if len(resp) != 1 || resp["status"] != "ok" {
		t.Fatalf("healthz response = %v, want only status=ok", resp)
	}
}

func TestServerBasePath(t *testing.T) {
	pub, priv := newTestKeyPair(t)
	secret := []byte("0123456789abcdef0123456789abcdef")
	now := time.Date(2026, 12, 30, 12, 0, 15, 0, time.UTC)

	cases := []struct {
		name      string
		basePath  string
		healthURL string
		activate  string
	}{
		{"trailing slash normalized", "/license/", "/license/healthz", "/license/api/v1/developer/activate"},
		{"custom prefix", "/custom/base", "/custom/base/healthz", "/custom/base/api/v1/developer/activate"},
		{"empty base path", "", "/healthz", "/api/v1/developer/activate"},
		{"root base path", "/", "/healthz", "/api/v1/developer/activate"},
	}

	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			cfg := DefaultConfig()
			cfg.RotationSecret = base64.StdEncoding.EncodeToString(secret)
			srv, err := NewServer(cfg, priv, nil, tc.basePath)
			if err != nil {
				t.Fatalf("NewServer(%q): %v", tc.basePath, err)
			}
			srv.now = func() time.Time { return now }
			h := srv.Handler()

			rec := doRequest(t, h, http.MethodGet, tc.healthURL, "192.0.2.50:4321", "", nil)
			if rec.Code != http.StatusOK {
				t.Fatalf("GET %s status = %d, want 200", tc.healthURL, rec.Code)
			}

			key := CodeForStep(secret, StepAt(now, testRotationSeconds))
			rec = doRequest(t, h, http.MethodPost, tc.activate, "192.0.2.50:4321", activationBody(key, testDeviceID, "", ""), nil)
			token := decodeToken(t, rec)
			claims, err := VerifyToken(pub, token)
			if err != nil {
				t.Fatalf("VerifyToken: %v", err)
			}
			if claims.DeviceID != testDeviceID {
				t.Fatalf("claims.DeviceID = %q, want %q", claims.DeviceID, testDeviceID)
			}
		})
	}

	t.Run("wrong base path returns 404", func(t *testing.T) {
		_, _, _, _, h := newActivationServer(t, nil)
		rec := doRequest(t, h, http.MethodGet, "/healthz", "192.0.2.51:4321", "", nil)
		if rec.Code != http.StatusNotFound {
			t.Fatalf("GET /healthz status = %d, want 404", rec.Code)
		}
	})
}

func TestNewServerValidatesArguments(t *testing.T) {
	pub, priv := newTestKeyPair(t)
	_ = pub
	validCfg := func() *Config {
		cfg := DefaultConfig()
		cfg.RotationSecret = base64.StdEncoding.EncodeToString([]byte("0123456789abcdef0123456789abcdef"))
		return cfg
	}

	cases := []struct {
		name           string
		cfg            *Config
		priv           ed25519.PrivateKey
		trustedProxies []string
	}{
		{"nil config", nil, priv, nil},
		{"missing rotation secret", func() *Config { c := validCfg(); c.RotationSecret = ""; return c }(), priv, nil},
		{"invalid rotation secret base64", func() *Config { c := validCfg(); c.RotationSecret = "not base64!"; return c }(), priv, nil},
		{"nil private key", validCfg(), nil, nil},
		{"short private key", validCfg(), ed25519.PrivateKey([]byte("short")), nil},
		{"invalid trusted proxy", validCfg(), priv, []string{"not-an-ip"}},
	}
	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			if _, err := NewServer(tc.cfg, tc.priv, tc.trustedProxies, "/license"); err == nil {
				t.Fatal("NewServer succeeded, want error")
			}
		})
	}

	t.Run("CIDR trusted proxy accepted", func(t *testing.T) {
		if _, err := NewServer(validCfg(), priv, []string{"10.0.17.0/24"}, "/license"); err != nil {
			t.Fatalf("NewServer with CIDR trusted proxy: %v", err)
		}
	})
}

func itoa(n int) string {
	if n == 0 {
		return "0"
	}
	var buf [20]byte
	i := len(buf)
	for n > 0 {
		i--
		buf[i] = byte('0' + n%10)
		n /= 10
	}
	return string(buf[i:])
}

func TestRateLimiterBoundsEntriesUnderFreshIPBurst(t *testing.T) {
	l := newRateLimiter(rateLimitFailures, rateLimitWindow)
	base := time.Date(2026, 12, 30, 12, 0, 0, 0, time.UTC)
	ipFor := func(i int) string {
		return fmt.Sprintf("10.%d.%d.%d", (i>>16)&0xff, (i>>8)&0xff, i&0xff)
	}

	for i := 0; i < rateLimitMaxEntries+250; i++ {
		l.recordFailure(ipFor(i), base.Add(time.Duration(i)*time.Millisecond))
	}
	if len(l.windows) > rateLimitMaxEntries {
		t.Fatalf("rate limiter retained %d entries, want <= %d", len(l.windows), rateLimitMaxEntries)
	}
	if _, ok := l.windows[ipFor(0)]; ok {
		t.Fatal("oldest rate limit entry was not evicted")
	}
	last := ipFor(rateLimitMaxEntries + 249)
	if _, ok := l.windows[last]; !ok {
		t.Fatal("most recent rate limit entry was evicted")
	}

	// Expired entries are pruned before live entries are evicted.
	later := base.Add(rateLimitWindow + time.Minute)
	l.recordFailure("203.0.113.9", later)
	if len(l.windows) != 1 {
		t.Fatalf("expired entries were not pruned: len=%d, want 1", len(l.windows))
	}

	// A fresh burst after pruning stays bounded and keeps the newest bucket usable.
	for i := 0; i < rateLimitMaxEntries+10; i++ {
		l.recordFailure(ipFor(i+100000), later.Add(time.Duration(i)*time.Millisecond))
	}
	if len(l.windows) > rateLimitMaxEntries {
		t.Fatalf("rate limiter retained %d entries after second burst, want <= %d", len(l.windows), rateLimitMaxEntries)
	}
	newest := ipFor(100000 + rateLimitMaxEntries + 9)
	for i := 0; i < rateLimitFailures; i++ {
		l.recordFailure(newest, later.Add(time.Duration(rateLimitMaxEntries+20+i)*time.Millisecond))
	}
	if !l.blocked(newest, later.Add(time.Duration(rateLimitMaxEntries+30)*time.Millisecond)) {
		t.Fatal("newest bucket did not reach the rate limit")
	}
}
