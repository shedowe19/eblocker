package license

import (
	"encoding/base64"
	"encoding/json"
	"io"
	"net/http"
	"net/http/httptest"
	"net/url"
	"regexp"
	"strconv"
	"strings"
	"testing"
	"time"

	"golang.org/x/crypto/bcrypt"
)

const (
	testAdminPassword = "correct-horse-battery-staple"
	testAdminIP       = "192.0.2.10:4567"
	testAdminPath     = "/license/admin"
)

type adminTestEnv struct {
	admin   *AdminServer
	secret  []byte
	clock   *time.Time
	handler http.Handler
}

func newAdminTestEnv(t *testing.T, trustedProxies []string) *adminTestEnv {
	t.Helper()
	hash, err := bcrypt.GenerateFromPassword([]byte(testAdminPassword), bcrypt.MinCost)
	if err != nil {
		t.Fatalf("bcrypt.GenerateFromPassword: %v", err)
	}
	secret := []byte("0123456789abcdef0123456789abcdef")
	cfg := DefaultConfig()
	cfg.AdminPasswordHash = string(hash)
	cfg.RotationSecret = base64.StdEncoding.EncodeToString(secret)
	cfg.RotationSeconds = 60

	now := time.Date(2026, 12, 30, 12, 0, 15, 0, time.UTC)
	admin := NewAdminServer(cfg, trustedProxies, "/license")
	admin.now = func() time.Time { return now }
	mux := http.NewServeMux()
	admin.Register(mux)
	return &adminTestEnv{admin: admin, secret: secret, clock: &now, handler: mux}
}

func (e *adminTestEnv) do(t *testing.T, method, target, remoteAddr string, form url.Values, cookies []*http.Cookie, headers map[string]string) *httptest.ResponseRecorder {
	t.Helper()
	var body io.Reader
	if form != nil {
		body = strings.NewReader(form.Encode())
	}
	req := httptest.NewRequest(method, target, body)
	if remoteAddr == "" {
		remoteAddr = testAdminIP
	}
	req.RemoteAddr = remoteAddr
	if form != nil {
		req.Header.Set("Content-Type", "application/x-www-form-urlencoded")
	}
	for _, c := range cookies {
		if c != nil {
			req.AddCookie(c)
		}
	}
	for k, v := range headers {
		req.Header.Set(k, v)
	}
	rec := httptest.NewRecorder()
	e.handler.ServeHTTP(rec, req)
	return rec
}

func (e *adminTestEnv) login(t *testing.T, remoteAddr string) *http.Cookie {
	t.Helper()
	if remoteAddr == "" {
		remoteAddr = testAdminIP
	}
	rec := e.do(t, http.MethodPost, testAdminPath+"/login", remoteAddr, url.Values{"password": {testAdminPassword}}, nil, nil)
	if rec.Code != http.StatusSeeOther {
		t.Fatalf("login status = %d, want 303 (body %q)", rec.Code, rec.Body.String())
	}
	if loc := rec.Header().Get("Location"); loc != testAdminPath {
		t.Fatalf("login Location = %q, want %q", loc, testAdminPath)
	}
	cookie := findAdminCookie(t, rec, adminSessionCookieName)
	if cookie == nil {
		t.Fatalf("login response missing %s cookie", adminSessionCookieName)
	}
	return cookie
}

func findAdminCookie(t *testing.T, rec *httptest.ResponseRecorder, name string) *http.Cookie {
	t.Helper()
	for _, c := range rec.Result().Cookies() {
		if c.Name == name {
			return c
		}
	}
	return nil
}

func TestAdminRequiresLogin(t *testing.T) {
	env := newAdminTestEnv(t, nil)
	gate := CodeForStep(env.secret, StepAt(*env.clock, 60))

	rec := env.do(t, http.MethodGet, testAdminPath, "", nil, nil, nil)
	if rec.Code != http.StatusOK {
		t.Fatalf("GET admin without session status = %d, want 200", rec.Code)
	}
	if ct := rec.Header().Get("Content-Type"); !strings.HasPrefix(ct, "text/html") {
		t.Fatalf("GET admin Content-Type = %q, want text/html", ct)
	}
	body := rec.Body.String()
	if !strings.Contains(body, `action="/license/admin/login"`) {
		t.Fatalf("login page missing login form action: %q", body)
	}
	if !strings.Contains(body, `name="password"`) {
		t.Fatalf("login page missing password field: %q", body)
	}
	if strings.Contains(body, gate) {
		t.Fatal("login page leaked the current developer key")
	}
	if strings.Contains(body, `id="current-key"`) {
		t.Fatal("unauthenticated GET admin rendered the dashboard")
	}

	rec = env.do(t, http.MethodGet, testAdminPath+"/api/current-key", "", nil, nil, nil)
	assertErrorResponse(t, rec, http.StatusUnauthorized, "unauthorized")
	if strings.Contains(rec.Body.String(), gate) {
		t.Fatal("unauthorized current-key response leaked the key")
	}

	bogus := &http.Cookie{Name: adminSessionCookieName, Value: "bogus-session-id"}
	rec = env.do(t, http.MethodGet, testAdminPath+"/api/current-key", "", nil, []*http.Cookie{bogus}, nil)
	assertErrorResponse(t, rec, http.StatusUnauthorized, "unauthorized")

	rec = env.do(t, http.MethodGet, testAdminPath, "", nil, []*http.Cookie{bogus}, nil)
	if rec.Code != http.StatusOK {
		t.Fatalf("GET admin with invalid session status = %d, want 200", rec.Code)
	}
	if strings.Contains(rec.Body.String(), `id="current-key"`) {
		t.Fatal("GET admin with invalid session rendered the dashboard")
	}

	// Missing password is rejected and does not authenticate.
	rec = env.do(t, http.MethodPost, testAdminPath+"/login", "", url.Values{}, nil, nil)
	if rec.Code != http.StatusUnauthorized {
		t.Fatalf("login without password status = %d, want 401", rec.Code)
	}
	if findAdminCookie(t, rec, adminSessionCookieName) != nil {
		t.Fatal("login without password set a session cookie")
	}
}

func TestLoginWrongPasswordRejectedAndRateLimited(t *testing.T) {
	env := newAdminTestEnv(t, nil)
	const ip = "192.0.2.50:1111"
	wrong := url.Values{"password": {"definitely-wrong"}}

	for attempt := 1; attempt <= 5; attempt++ {
		rec := env.do(t, http.MethodPost, testAdminPath+"/login", ip, wrong, nil, nil)
		if rec.Code != http.StatusUnauthorized {
			t.Fatalf("wrong password attempt %d status = %d, want 401", attempt, rec.Code)
		}
		if findAdminCookie(t, rec, adminSessionCookieName) != nil {
			t.Fatalf("wrong password attempt %d set a session cookie", attempt)
		}
		if strings.Contains(rec.Body.String(), "definitely-wrong") {
			t.Fatal("login response echoed the submitted password")
		}
	}

	rec := env.do(t, http.MethodPost, testAdminPath+"/login", ip, wrong, nil, nil)
	if rec.Code != http.StatusTooManyRequests {
		t.Fatalf("6th failed login status = %d, want 429", rec.Code)
	}
	if findAdminCookie(t, rec, adminSessionCookieName) != nil {
		t.Fatal("rate-limited login set a session cookie")
	}

	// Even the correct password is rejected while the IP is blocked.
	correct := url.Values{"password": {testAdminPassword}}
	rec = env.do(t, http.MethodPost, testAdminPath+"/login", ip, correct, nil, nil)
	if rec.Code != http.StatusTooManyRequests {
		t.Fatalf("correct password from blocked IP status = %d, want 429", rec.Code)
	}
	if findAdminCookie(t, rec, adminSessionCookieName) != nil {
		t.Fatal("blocked login set a session cookie")
	}

	// Another client IP is not affected by the first IP's failures.
	other := env.do(t, http.MethodPost, testAdminPath+"/login", "192.0.2.51:2222", correct, nil, nil)
	if other.Code != http.StatusSeeOther {
		t.Fatalf("login from other IP status = %d, want 303", other.Code)
	}
	if findAdminCookie(t, other, adminSessionCookieName) == nil {
		t.Fatal("login from other IP did not set a session cookie")
	}

	// Once the five minute window expires the IP may log in again.
	*env.clock = env.clock.Add(5 * time.Minute)
	rec = env.do(t, http.MethodPost, testAdminPath+"/login", ip, correct, nil, nil)
	if rec.Code != http.StatusSeeOther {
		t.Fatalf("login after rate limit window status = %d, want 303", rec.Code)
	}
}

func TestLoginSetsSecureSessionCookie(t *testing.T) {
	env := newAdminTestEnv(t, nil)
	rec := env.do(t, http.MethodPost, testAdminPath+"/login", "", url.Values{"password": {testAdminPassword}}, nil, nil)
	if rec.Code != http.StatusSeeOther {
		t.Fatalf("login status = %d, want 303 (body %q)", rec.Code, rec.Body.String())
	}
	if strings.Contains(rec.Body.String(), testAdminPassword) {
		t.Fatal("login response leaked the password")
	}

	cookie := findAdminCookie(t, rec, "eblocker_license_session")
	if cookie == nil {
		t.Fatalf("login response missing eblocker_license_session cookie (Set-Cookie %q)", rec.Header().Get("Set-Cookie"))
	}
	if !cookie.HttpOnly {
		t.Fatal("session cookie is not HttpOnly")
	}
	if !cookie.Secure {
		t.Fatal("session cookie is not Secure")
	}
	if cookie.SameSite != http.SameSiteStrictMode {
		t.Fatalf("session cookie SameSite = %v, want Strict", cookie.SameSite)
	}
	if cookie.Path != "/license/admin" {
		t.Fatalf("session cookie Path = %q, want /license/admin", cookie.Path)
	}
	if cookie.Value == "" {
		t.Fatal("session cookie has empty value")
	}
	rawID, err := base64.RawURLEncoding.DecodeString(cookie.Value)
	if err != nil || len(rawID) != 32 {
		t.Fatalf("session cookie value %q does not encode 32 random bytes (err %v, len %d)", cookie.Value, err, len(rawID))
	}

	rawSetCookie := rec.Header().Get("Set-Cookie")
	for _, want := range []string{"eblocker_license_session=", "Path=/license/admin", "HttpOnly", "Secure", "SameSite=Strict"} {
		if !strings.Contains(rawSetCookie, want) {
			t.Fatalf("Set-Cookie %q missing %q", rawSetCookie, want)
		}
	}

	// Logging in again must create a fresh random session id.
	rec2 := env.do(t, http.MethodPost, testAdminPath+"/login", "", url.Values{"password": {testAdminPassword}}, nil, nil)
	if rec2.Code != http.StatusSeeOther {
		t.Fatalf("second login status = %d, want 303", rec2.Code)
	}
	cookie2 := findAdminCookie(t, rec2, "eblocker_license_session")
	if cookie2 == nil {
		t.Fatal("second login response missing session cookie")
	}
	if cookie2.Value == cookie.Value {
		t.Fatal("two logins returned the same session id")
	}

	// The cookie authenticates API and page requests.
	rec = env.do(t, http.MethodGet, testAdminPath+"/api/current-key", "", nil, []*http.Cookie{cookie}, nil)
	if rec.Code != http.StatusOK {
		t.Fatalf("current-key with session status = %d, want 200", rec.Code)
	}
}

func TestCurrentKeyReturnsCurrentPreviousAndValidUntil(t *testing.T) {
	env := newAdminTestEnv(t, nil)
	cookie := env.login(t, "")

	type licenseJSON struct {
		ProductID   string   `json:"productId"`
		ProductName string   `json:"productName"`
		Features    []string `json:"features"`
	}
	type keyJSON struct {
		Key             string      `json:"key"`
		PreviousKey     string      `json:"previousKey"`
		ValidUntil      int64       `json:"validUntil"`
		RotationSeconds int         `json:"rotationSeconds"`
		StandardLicense licenseJSON `json:"standardLicense"`
	}

	fetch := func() keyJSON {
		t.Helper()
		rec := env.do(t, http.MethodGet, testAdminPath+"/api/current-key", "", nil, []*http.Cookie{cookie}, nil)
		if rec.Code != http.StatusOK {
			t.Fatalf("current-key status = %d, want 200 (body %q)", rec.Code, rec.Body.String())
		}
		if ct := rec.Header().Get("Content-Type"); !strings.HasPrefix(ct, "application/json") {
			t.Fatalf("current-key Content-Type = %q, want application/json", ct)
		}
		var raw map[string]json.RawMessage
		if err := json.Unmarshal(rec.Body.Bytes(), &raw); err != nil {
			t.Fatalf("current-key response is not JSON: %v", err)
		}
		for _, field := range []string{"key", "previousKey", "validUntil", "rotationSeconds", "standardLicense"} {
			if _, ok := raw[field]; !ok {
				t.Fatalf("current-key JSON missing field %q: %s", field, rec.Body.String())
			}
		}
		var rawLicense map[string]json.RawMessage
		if err := json.Unmarshal(raw["standardLicense"], &rawLicense); err != nil {
			t.Fatalf("unmarshal standardLicense: %v", err)
		}
		for _, field := range []string{"productId", "productName", "features"} {
			if _, ok := rawLicense[field]; !ok {
				t.Fatalf("standardLicense JSON missing field %q: %s", field, raw["standardLicense"])
			}
		}
		var payload keyJSON
		if err := json.Unmarshal(rec.Body.Bytes(), &payload); err != nil {
			t.Fatalf("decode current-key response: %v", err)
		}
		return payload
	}

	step := StepAt(*env.clock, 60)
	wantValidUntil := (step + 1) * 60
	payload := fetch()
	if payload.Key != CodeForStep(env.secret, step) {
		t.Fatalf("key = %q, want %q", payload.Key, CodeForStep(env.secret, step))
	}
	if payload.PreviousKey != CodeForStep(env.secret, step-1) {
		t.Fatalf("previousKey = %q, want %q", payload.PreviousKey, CodeForStep(env.secret, step-1))
	}
	if payload.ValidUntil != wantValidUntil {
		t.Fatalf("validUntil = %d, want next step boundary %d", payload.ValidUntil, wantValidUntil)
	}
	if !time.Unix(payload.ValidUntil, 0).After(*env.clock) {
		t.Fatalf("validUntil %d is not after current time %d", payload.ValidUntil, env.clock.Unix())
	}
	if payload.RotationSeconds != 60 {
		t.Fatalf("rotationSeconds = %d, want 60", payload.RotationSeconds)
	}
	if payload.StandardLicense.ProductID != "FAMLFT" {
		t.Fatalf("standardLicense.productId = %q, want FAMLFT", payload.StandardLicense.ProductID)
	}
	if payload.StandardLicense.ProductName != "eBlocker Family Lifetime (Cube)" {
		t.Fatalf("standardLicense.productName = %q, want %q", payload.StandardLicense.ProductName, "eBlocker Family Lifetime (Cube)")
	}
	if got := strings.Join(payload.StandardLicense.Features, ","); got != "WOL,BAS,PRO,FAM" {
		t.Fatalf("standardLicense.features = %v, want [WOL BAS PRO FAM]", payload.StandardLicense.Features)
	}
	if len(payload.Key) != CodeLength {
		t.Fatalf("key length = %d, want %d", len(payload.Key), CodeLength)
	}

	// At the step boundary the key rolls over and the old key becomes the
	// previous key, with validUntil moving to the following boundary.
	*env.clock = time.Unix(wantValidUntil, 0).UTC()
	next := fetch()
	if next.Key != CodeForStep(env.secret, step+1) {
		t.Fatalf("rolled key = %q, want %q", next.Key, CodeForStep(env.secret, step+1))
	}
	if next.PreviousKey != payload.Key {
		t.Fatalf("rolled previousKey = %q, want previous current key %q", next.PreviousKey, payload.Key)
	}
	if next.ValidUntil != wantValidUntil+60 {
		t.Fatalf("rolled validUntil = %d, want %d", next.ValidUntil, wantValidUntil+60)
	}
}

func TestLogoutAndSessionExpiry(t *testing.T) {
	env := newAdminTestEnv(t, nil)
	cookie := env.login(t, "")

	// Authenticated GET admin renders the dashboard with key and license.
	step := StepAt(*env.clock, 60)
	key := CodeForStep(env.secret, step)
	previous := CodeForStep(env.secret, step-1)
	rec := env.do(t, http.MethodGet, testAdminPath, "", nil, []*http.Cookie{cookie}, nil)
	if rec.Code != http.StatusOK {
		t.Fatalf("authenticated GET admin status = %d, want 200", rec.Code)
	}
	body := rec.Body.String()
	for _, want := range []string{
		`id="current-key"`,
		key,
		`id="previous-key"`,
		previous,
		`id="countdown"`,
		"FAMLFT",
		"eBlocker Family Lifetime (Cube)",
		"WOL", "BAS", "PRO", "FAM",
		`action="/license/admin/logout"`,
	} {
		if !strings.Contains(body, want) {
			t.Fatalf("dashboard missing %q", want)
		}
	}
	if strings.Contains(body, `action="/license/admin/login"`) {
		t.Fatal("authenticated GET admin rendered the login form")
	}

	// Logout invalidates the session server-side and clears the cookie.
	rec = env.do(t, http.MethodPost, testAdminPath+"/logout", "", nil, []*http.Cookie{cookie}, nil)
	if rec.Code != http.StatusSeeOther {
		t.Fatalf("logout status = %d, want 303", rec.Code)
	}
	cleared := findAdminCookie(t, rec, adminSessionCookieName)
	if cleared == nil {
		t.Fatal("logout response missing clearing cookie")
	}
	if cleared.MaxAge >= 0 && cleared.Value != "" {
		t.Fatalf("logout cookie not cleared: MaxAge=%d Value=%q", cleared.MaxAge, cleared.Value)
	}
	if cleared.Path != "/license/admin" {
		t.Fatalf("logout cookie Path = %q, want /license/admin", cleared.Path)
	}
	rec = env.do(t, http.MethodGet, testAdminPath+"/api/current-key", "", nil, []*http.Cookie{cookie}, nil)
	assertErrorResponse(t, rec, http.StatusUnauthorized, "unauthorized")
	rec = env.do(t, http.MethodGet, testAdminPath, "", nil, []*http.Cookie{cookie}, nil)
	if strings.Contains(rec.Body.String(), `id="current-key"`) {
		t.Fatal("logged out session still shows the dashboard")
	}

	// A session stays valid shortly before 30 minutes idle and the idle timer
	// is refreshed by activity.
	cookie = env.login(t, "")
	*env.clock = env.clock.Add(29*time.Minute + 59*time.Second)
	rec = env.do(t, http.MethodGet, testAdminPath+"/api/current-key", "", nil, []*http.Cookie{cookie}, nil)
	if rec.Code != http.StatusOK {
		t.Fatalf("session expired before 30 minutes idle: status = %d", rec.Code)
	}
	*env.clock = env.clock.Add(29*time.Minute + 59*time.Second)
	rec = env.do(t, http.MethodGet, testAdminPath+"/api/current-key", "", nil, []*http.Cookie{cookie}, nil)
	if rec.Code != http.StatusOK {
		t.Fatalf("idle timer was not refreshed by activity: status = %d", rec.Code)
	}

	// 30 minutes without activity expires the session.
	*env.clock = env.clock.Add(30 * time.Minute)
	rec = env.do(t, http.MethodGet, testAdminPath+"/api/current-key", "", nil, []*http.Cookie{cookie}, nil)
	assertErrorResponse(t, rec, http.StatusUnauthorized, "unauthorized")
	rec = env.do(t, http.MethodGet, testAdminPath, "", nil, []*http.Cookie{cookie}, nil)
	if rec.Code != http.StatusOK {
		t.Fatalf("GET admin with expired session status = %d, want 200 login page", rec.Code)
	}
	if strings.Contains(rec.Body.String(), `id="current-key"`) {
		t.Fatal("expired session still shows the dashboard")
	}

	// A fresh session expires exactly 30 minutes after login when unused.
	cookie = env.login(t, "")
	*env.clock = env.clock.Add(30 * time.Minute)
	rec = env.do(t, http.MethodGet, testAdminPath+"/api/current-key", "", nil, []*http.Cookie{cookie}, nil)
	assertErrorResponse(t, rec, http.StatusUnauthorized, "unauthorized")
}

func TestAdminResponsesNoStoreAndSecurityHeaders(t *testing.T) {
	env := newAdminTestEnv(t, nil)

	loginPage := env.do(t, http.MethodGet, testAdminPath, "", nil, nil, nil)
	unauthKey := env.do(t, http.MethodGet, testAdminPath+"/api/current-key", "", nil, nil, nil)
	wrongLogin := env.do(t, http.MethodPost, testAdminPath+"/login", "", url.Values{"password": {"wrong"}}, nil, nil)
	login := env.do(t, http.MethodPost, testAdminPath+"/login", "", url.Values{"password": {testAdminPassword}}, nil, nil)
	cookie := findAdminCookie(t, login, adminSessionCookieName)
	if cookie == nil {
		t.Fatal("login response missing session cookie")
	}
	dashboard := env.do(t, http.MethodGet, testAdminPath, "", nil, []*http.Cookie{cookie}, nil)
	authKey := env.do(t, http.MethodGet, testAdminPath+"/api/current-key", "", nil, []*http.Cookie{cookie}, nil)
	logout := env.do(t, http.MethodPost, testAdminPath+"/logout", "", nil, []*http.Cookie{cookie}, nil)

	cases := []struct {
		name string
		rec  *httptest.ResponseRecorder
	}{
		{"login page", loginPage},
		{"unauthorized current-key", unauthKey},
		{"wrong login", wrongLogin},
		{"successful login", login},
		{"dashboard", dashboard},
		{"authorized current-key", authKey},
		{"logout", logout},
	}
	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			h := tc.rec.Header()
			if got := h.Get("Cache-Control"); got != "no-store" {
				t.Fatalf("Cache-Control = %q, want no-store", got)
			}
			if got := h.Get("X-Frame-Options"); got != "DENY" {
				t.Fatalf("X-Frame-Options = %q, want DENY", got)
			}
			if got := h.Get("X-Content-Type-Options"); got != "nosniff" {
				t.Fatalf("X-Content-Type-Options = %q, want nosniff", got)
			}
			csp := h.Get("Content-Security-Policy")
			if !strings.HasPrefix(csp, "default-src 'self'") {
				t.Fatalf("Content-Security-Policy = %q, want it to start with default-src 'self'", csp)
			}
			if strings.Contains(csp, "unsafe-inline") {
				t.Fatalf("Content-Security-Policy %q must not allow unsafe-inline", csp)
			}
		})
	}

	// HTML pages use inline assets guarded by the per-response CSP nonce and
	// load no external resources.
	if loginPage.Code != http.StatusOK || dashboard.Code != http.StatusOK {
		t.Fatalf("page statuses = %d/%d, want 200/200", loginPage.Code, dashboard.Code)
	}
	noncePattern := regexp.MustCompile(`'nonce-([A-Za-z0-9_-]+)'`)
	for name, rec := range map[string]*httptest.ResponseRecorder{"login page": loginPage, "dashboard": dashboard} {
		csp := rec.Header().Get("Content-Security-Policy")
		match := noncePattern.FindStringSubmatch(csp)
		if match == nil {
			t.Fatalf("%s CSP missing nonce: %q", name, csp)
		}
		nonce := match[1]
		body := rec.Body.String()
		if !strings.Contains(body, `<style nonce="`+nonce+`">`) {
			t.Fatalf("%s missing inline style with CSP nonce", name)
		}
		if !strings.Contains(body, `<script nonce="`+nonce+`">`) {
			t.Fatalf("%s missing inline script with CSP nonce", name)
		}
		if strings.Contains(body, "<link") {
			t.Fatalf("%s references external stylesheet/link", name)
		}
		if strings.Contains(body, "http://") || strings.Contains(body, "https://") {
			t.Fatalf("%s references external URL", name)
		}
		if name == "dashboard" && !strings.Contains(body, "/admin/api/current-key") {
			t.Fatal("dashboard script does not reference the current-key endpoint")
		}
	}
}

func TestAdminLoginRateLimitUsesClientIPAndTrustedProxies(t *testing.T) {
	env := newAdminTestEnv(t, []string{"10.0.17.138"})
	const proxyPeer = "10.0.17.138:5555"
	wrong := url.Values{"password": {"wrong"}}

	// Forwarded headers from the trusted proxy are honored for rate limiting.
	for attempt := 1; attempt <= 5; attempt++ {
		rec := env.do(t, http.MethodPost, testAdminPath+"/login", proxyPeer, wrong, nil, map[string]string{"X-Real-IP": "203.0.113.7"})
		if rec.Code != http.StatusUnauthorized {
			t.Fatalf("trusted proxy attempt %d status = %d, want 401", attempt, rec.Code)
		}
	}
	rec := env.do(t, http.MethodPost, testAdminPath+"/login", proxyPeer, url.Values{"password": {testAdminPassword}}, nil, map[string]string{"X-Real-IP": "203.0.113.7"})
	if rec.Code != http.StatusTooManyRequests {
		t.Fatalf("blocked forwarded client status = %d, want 429", rec.Code)
	}
	rec = env.do(t, http.MethodPost, testAdminPath+"/login", proxyPeer, url.Values{"password": {testAdminPassword}}, nil, map[string]string{"X-Real-IP": "203.0.113.8"})
	if rec.Code != http.StatusSeeOther {
		t.Fatalf("other forwarded client status = %d, want 303", rec.Code)
	}

	// Untrusted peers cannot evade the limiter by spoofing forwarding headers.
	const untrustedPeer = "192.0.2.99:1234"
	for attempt := 1; attempt <= 5; attempt++ {
		spoofed := "198.51.100." + strconv.Itoa(attempt)
		rec := env.do(t, http.MethodPost, testAdminPath+"/login", untrustedPeer, wrong, nil, map[string]string{
			"X-Real-IP":       spoofed,
			"X-Forwarded-For": spoofed,
		})
		if rec.Code != http.StatusUnauthorized {
			t.Fatalf("untrusted peer attempt %d status = %d, want 401", attempt, rec.Code)
		}
	}
	rec = env.do(t, http.MethodPost, testAdminPath+"/login", untrustedPeer, url.Values{"password": {testAdminPassword}}, nil, map[string]string{"X-Real-IP": "198.51.100.200"})
	if rec.Code != http.StatusTooManyRequests {
		t.Fatalf("spoofed header evaded rate limit: status = %d, want 429", rec.Code)
	}
}

func TestAdminBasePathRedirectsToAdmin(t *testing.T) {
	cfg := DefaultConfig()
	cases := []struct {
		name      string
		basePath  string
		request   string
		location  string
		wantFound bool
	}{
		{"default prefix trailing slash", "/license", "/license/", "/license/admin", true},
		{"default prefix bare", "/license", "/license", "/license/admin", true},
		{"custom prefix trailing slash", "/custom", "/custom/", "/custom/admin", true},
		{"custom prefix bare", "/custom", "/custom", "/custom/admin", true},
		{"empty prefix root", "", "/", "", false},
		{"root prefix root", "/", "/", "", false},
	}
	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			admin := NewAdminServer(cfg, nil, tc.basePath)
			mux := http.NewServeMux()
			admin.Register(mux)

			req := httptest.NewRequest(http.MethodGet, tc.request, nil)
			req.RemoteAddr = testAdminIP
			rec := httptest.NewRecorder()
			mux.ServeHTTP(rec, req)
			if !tc.wantFound {
				if rec.Code == http.StatusFound {
					t.Fatalf("GET %s status = %d, want no admin redirect", tc.request, rec.Code)
				}
				return
			}
			if rec.Code != http.StatusFound {
				t.Fatalf("GET %s status = %d, want 302 (body %q)", tc.request, rec.Code, rec.Body.String())
			}
			if location := rec.Header().Get("Location"); location != tc.location {
				t.Fatalf("GET %s Location = %q, want %q", tc.request, location, tc.location)
			}
			if got := rec.Header().Get("Cache-Control"); got != "no-store" {
				t.Fatalf("GET %s Cache-Control = %q, want no-store", tc.request, got)
			}
			if got := rec.Header().Get("X-Frame-Options"); got != "DENY" {
				t.Fatalf("GET %s X-Frame-Options = %q, want DENY", tc.request, got)
			}
		})
	}
}

func TestAdminBasePath(t *testing.T) {
	hash, err := bcrypt.GenerateFromPassword([]byte(testAdminPassword), bcrypt.MinCost)
	if err != nil {
		t.Fatalf("bcrypt.GenerateFromPassword: %v", err)
	}
	cfg := DefaultConfig()
	cfg.AdminPasswordHash = string(hash)
	cfg.RotationSecret = base64.StdEncoding.EncodeToString([]byte("0123456789abcdef0123456789abcdef"))

	cases := []struct {
		name     string
		basePath string
		admin    string
		cookie   string
	}{
		{"custom prefix", "/custom", "/custom/admin", "/custom/admin"},
		{"trailing slash", "/custom/", "/custom/admin", "/custom/admin"},
		{"empty prefix", "", "/admin", "/admin"},
		{"root prefix", "/", "/admin", "/admin"},
	}
	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			admin := NewAdminServer(cfg, nil, tc.basePath)
			mux := http.NewServeMux()
			admin.Register(mux)

			req := httptest.NewRequest(http.MethodPost, tc.admin+"/login", strings.NewReader(url.Values{"password": {testAdminPassword}}.Encode()))
			req.RemoteAddr = testAdminIP
			req.Header.Set("Content-Type", "application/x-www-form-urlencoded")
			rec := httptest.NewRecorder()
			mux.ServeHTTP(rec, req)
			if rec.Code != http.StatusSeeOther {
				t.Fatalf("login status = %d, want 303 (body %q)", rec.Code, rec.Body.String())
			}
			location := rec.Header().Get("Location")
			if location != tc.admin {
				t.Fatalf("login Location = %q, want %q", location, tc.admin)
			}
			cookie := findAdminCookie(t, rec, adminSessionCookieName)
			if cookie == nil {
				t.Fatal("login response missing session cookie")
			}
			if cookie.Path != tc.cookie {
				t.Fatalf("cookie Path = %q, want %q", cookie.Path, tc.cookie)
			}

			req = httptest.NewRequest(http.MethodGet, tc.admin+"/api/current-key", nil)
			req.RemoteAddr = testAdminIP
			req.AddCookie(cookie)
			rec = httptest.NewRecorder()
			mux.ServeHTTP(rec, req)
			if rec.Code != http.StatusOK {
				t.Fatalf("current-key under base path %q status = %d, want 200", tc.basePath, rec.Code)
			}
		})
	}
}
