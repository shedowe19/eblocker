package license

import (
	"bytes"
	"context"
	"crypto/rand"
	_ "embed"
	"encoding/base64"
	"html/template"
	"net/http"
	"net/netip"
	"strings"
	"sync"
	"time"

	"golang.org/x/crypto/bcrypt"
)

const (
	adminSessionCookieName  = "eblocker_license_session"
	adminSessionIdleTimeout = 30 * time.Minute
	adminSessionIDBytes     = 32
	adminLoginMaxFailures   = 5
	adminLoginWindow        = 5 * time.Minute
	adminMaxLoginBodyBytes  = 4 * 1024
	adminNonceBytes         = 16
)

//go:embed templates/admin.html
var adminPageHTML string

var adminPageTemplate = template.Must(template.New("admin").Parse(adminPageHTML))

// AdminServer serves the password-protected admin page showing the rotating
// developer key and the stored standard license.
type AdminServer struct {
	secret          []byte
	rotationSeconds int
	trustedProxies  []netip.Prefix
	basePath        string
	passwordHash    []byte
	standardLicense StandardLicense
	now             func() time.Time
	limiter         *rateLimiter

	sessionsMu sync.Mutex
	sessions   map[string]time.Time
}

type adminKeyResponse struct {
	Key             string          `json:"key"`
	PreviousKey     string          `json:"previousKey"`
	ValidUntil      int64           `json:"validUntil"`
	RotationSeconds int             `json:"rotationSeconds"`
	StandardLicense StandardLicense `json:"standardLicense"`
}

type adminPageData struct {
	BasePath        string
	Nonce           string
	Authenticated   bool
	Error           string
	CurrentKey      string
	PreviousKey     string
	ValidUntil      int64
	Remaining       int64
	RotationSeconds int
	License         StandardLicense
}

type adminNonceContextKey struct{}

// NewAdminServer creates an admin server for cfg. trustedProxies lists IP
// addresses or CIDR prefixes whose forwarding headers are trusted for login
// rate limiting, and basePath is the URL prefix (for example "/license").
func NewAdminServer(cfg *Config, trustedProxies []string, basePath string) *AdminServer {
	prefix, err := normalizeBasePath(basePath)
	if err != nil {
		prefix = ""
	}
	proxies, err := parseTrustedProxies(trustedProxies)
	if err != nil {
		proxies = nil
	}

	rotationSeconds := defaultRotationSeconds
	standardLicense := StandardLicense{Features: []string{}}
	var secret []byte
	var passwordHash string
	if cfg != nil {
		if cfg.RotationSeconds > 0 {
			rotationSeconds = cfg.RotationSeconds
		}
		if encoded := strings.TrimSpace(cfg.RotationSecret); encoded != "" {
			if decoded, err := base64.StdEncoding.DecodeString(encoded); err == nil && len(decoded) > 0 {
				secret = decoded
			}
		}
		standardLicense = cfg.StandardLicense
		if standardLicense.Features == nil {
			standardLicense.Features = []string{}
		} else {
			standardLicense.Features = append([]string{}, standardLicense.Features...)
		}
		passwordHash = cfg.AdminPasswordHash
	}

	return &AdminServer{
		secret:          secret,
		rotationSeconds: rotationSeconds,
		trustedProxies:  proxies,
		basePath:        prefix,
		passwordHash:    []byte(passwordHash),
		standardLicense: standardLicense,
		now:             time.Now,
		limiter:         newRateLimiter(adminLoginMaxFailures, adminLoginWindow),
		sessions:        make(map[string]time.Time),
	}
}

// Register adds the admin page, login, logout and current-key API routes to
// mux under the configured base path.
func (a *AdminServer) Register(mux *http.ServeMux) {
	if mux == nil {
		return
	}
	prefix := a.basePath
	if prefix != "" {
		mux.HandleFunc("GET "+prefix+"/{$}", a.withSecurityHeaders(a.handleAdminRedirect))
		mux.HandleFunc("GET "+prefix, a.withSecurityHeaders(a.handleAdminRedirect))
	}
	mux.HandleFunc("GET "+prefix+"/admin", a.withSecurityHeaders(a.handleAdminPage))
	mux.HandleFunc("POST "+prefix+"/admin/login", a.withSecurityHeaders(a.handleLogin))
	mux.HandleFunc("POST "+prefix+"/admin/logout", a.withSecurityHeaders(a.handleLogout))
	mux.HandleFunc("GET "+prefix+"/admin/api/current-key", a.withSecurityHeaders(a.handleCurrentKey))
}

func (a *AdminServer) withSecurityHeaders(next http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		h := w.Header()
		h.Set("Cache-Control", "no-store")
		h.Set("Pragma", "no-cache")
		h.Set("X-Frame-Options", "DENY")
		h.Set("X-Content-Type-Options", "nosniff")
		h.Set("Referrer-Policy", "no-referrer")

		nonce, err := randomAdminToken(adminNonceBytes)
		if err != nil {
			h.Set("Content-Security-Policy", "default-src 'self'; base-uri 'none'; form-action 'self'; frame-ancestors 'none'")
			next(w, r)
			return
		}
		h.Set("Content-Security-Policy", "default-src 'self'; script-src 'nonce-"+nonce+"'; style-src 'nonce-"+nonce+"'; base-uri 'none'; form-action 'self'; frame-ancestors 'none'")
		next(w, r.WithContext(context.WithValue(r.Context(), adminNonceContextKey{}, nonce)))
	}
}

func (a *AdminServer) handleAdminRedirect(w http.ResponseWriter, r *http.Request) {
	http.Redirect(w, r, a.basePath+"/admin", http.StatusFound)
}

func (a *AdminServer) handleAdminPage(w http.ResponseWriter, r *http.Request) {
	now := a.now()
	_, authenticated := a.authenticate(r, now)

	data := a.basePageData(r)
	data.Authenticated = authenticated
	if authenticated {
		snapshot := a.keySnapshot(now)
		data.CurrentKey = snapshot.Key
		data.PreviousKey = snapshot.PreviousKey
		data.ValidUntil = snapshot.ValidUntil
		data.RotationSeconds = snapshot.RotationSeconds
		data.Remaining = snapshot.ValidUntil - now.Unix()
		if data.Remaining < 0 {
			data.Remaining = 0
		}
		data.License = snapshot.StandardLicense
	}
	a.renderAdminPage(w, http.StatusOK, data)
}

func (a *AdminServer) handleLogin(w http.ResponseWriter, r *http.Request) {
	now := a.now()
	ip := a.clientIP(r)
	if a.limiter.blocked(ip, now) {
		w.Header().Set("Retry-After", "300")
		a.renderLoginError(w, r, http.StatusTooManyRequests, "Too many failed login attempts. Please try again later.")
		return
	}

	r.Body = http.MaxBytesReader(w, r.Body, adminMaxLoginBodyBytes)
	if err := r.ParseForm(); err != nil {
		a.limiter.recordFailure(ip, now)
		a.renderLoginError(w, r, http.StatusUnauthorized, "Invalid login request.")
		return
	}
	password := r.PostFormValue("password")
	if password == "" || bcrypt.CompareHashAndPassword(a.passwordHash, []byte(password)) != nil {
		a.limiter.recordFailure(ip, now)
		a.renderLoginError(w, r, http.StatusUnauthorized, "Invalid password.")
		return
	}

	sessionID, err := a.createSession(now)
	if err != nil {
		http.Error(w, "internal error", http.StatusInternalServerError)
		return
	}
	http.SetCookie(w, &http.Cookie{
		Name:     adminSessionCookieName,
		Value:    sessionID,
		Path:     a.basePath + "/admin",
		HttpOnly: true,
		Secure:   true,
		SameSite: http.SameSiteStrictMode,
	})
	http.Redirect(w, r, a.basePath+"/admin", http.StatusSeeOther)
}

func (a *AdminServer) renderLoginError(w http.ResponseWriter, r *http.Request, status int, message string) {
	data := a.basePageData(r)
	data.Error = message
	a.renderAdminPage(w, status, data)
}

func (a *AdminServer) handleLogout(w http.ResponseWriter, r *http.Request) {
	if cookie, err := r.Cookie(adminSessionCookieName); err == nil && cookie.Value != "" {
		a.sessionsMu.Lock()
		delete(a.sessions, cookie.Value)
		a.sessionsMu.Unlock()
	}
	http.SetCookie(w, &http.Cookie{
		Name:     adminSessionCookieName,
		Value:    "",
		Path:     a.basePath + "/admin",
		MaxAge:   -1,
		HttpOnly: true,
		Secure:   true,
		SameSite: http.SameSiteStrictMode,
	})
	http.Redirect(w, r, a.basePath+"/admin", http.StatusSeeOther)
}

func (a *AdminServer) handleCurrentKey(w http.ResponseWriter, r *http.Request) {
	now := a.now()
	if _, ok := a.authenticate(r, now); !ok {
		writeJSON(w, http.StatusUnauthorized, map[string]string{"error": "unauthorized"})
		return
	}
	writeJSON(w, http.StatusOK, a.keySnapshot(now))
}

func (a *AdminServer) keySnapshot(now time.Time) adminKeyResponse {
	step := StepAt(now, a.rotationSeconds)
	validUntil := (step + 1) * int64(a.rotationSeconds)
	return adminKeyResponse{
		Key:             CodeForStep(a.secret, step),
		PreviousKey:     CodeForStep(a.secret, step-1),
		ValidUntil:      validUntil,
		RotationSeconds: a.rotationSeconds,
		StandardLicense: a.standardLicense,
	}
}

func (a *AdminServer) basePageData(r *http.Request) adminPageData {
	nonce, _ := r.Context().Value(adminNonceContextKey{}).(string)
	return adminPageData{
		BasePath: a.basePath,
		Nonce:    nonce,
		License:  a.standardLicense,
	}
}

func (a *AdminServer) renderAdminPage(w http.ResponseWriter, status int, data adminPageData) {
	var buf bytes.Buffer
	if err := adminPageTemplate.Execute(&buf, data); err != nil {
		http.Error(w, "internal error", http.StatusInternalServerError)
		return
	}
	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	w.WriteHeader(status)
	_, _ = w.Write(buf.Bytes())
}

func (a *AdminServer) createSession(now time.Time) (string, error) {
	raw := make([]byte, adminSessionIDBytes)
	if _, err := rand.Read(raw); err != nil {
		return "", err
	}
	id := base64.RawURLEncoding.EncodeToString(raw)

	a.sessionsMu.Lock()
	defer a.sessionsMu.Unlock()
	for existing, lastSeen := range a.sessions {
		if !now.Before(lastSeen.Add(adminSessionIdleTimeout)) {
			delete(a.sessions, existing)
		}
	}
	a.sessions[id] = now
	return id, nil
}

func (a *AdminServer) authenticate(r *http.Request, now time.Time) (string, bool) {
	cookie, err := r.Cookie(adminSessionCookieName)
	if err != nil || cookie.Value == "" {
		return "", false
	}
	a.sessionsMu.Lock()
	defer a.sessionsMu.Unlock()
	lastSeen, ok := a.sessions[cookie.Value]
	if !ok {
		return "", false
	}
	if !now.Before(lastSeen.Add(adminSessionIdleTimeout)) {
		delete(a.sessions, cookie.Value)
		return "", false
	}
	a.sessions[cookie.Value] = now
	return cookie.Value, true
}

func randomAdminToken(n int) (string, error) {
	raw := make([]byte, n)
	if _, err := rand.Read(raw); err != nil {
		return "", err
	}
	return base64.RawURLEncoding.EncodeToString(raw), nil
}

func (a *AdminServer) isTrustedProxy(addr netip.Addr) bool {
	for _, prefix := range a.trustedProxies {
		if prefix.Contains(addr) {
			return true
		}
	}
	return false
}

// clientIP returns the address used for login rate limiting. Forwarding
// headers are only honored when the socket peer is loopback or a configured
// trusted proxy.
func (a *AdminServer) clientIP(r *http.Request) string {
	peer := remoteIP(r.RemoteAddr)
	if !peer.IsValid() {
		return r.RemoteAddr
	}
	if !peer.IsLoopback() && !a.isTrustedProxy(peer) {
		return peer.String()
	}

	if addr, ok := parseIP(r.Header.Get("X-Real-IP")); ok {
		return addr.String()
	}

	values := r.Header.Values("X-Forwarded-For")
	for vi := len(values) - 1; vi >= 0; vi-- {
		entries := strings.Split(values[vi], ",")
		for i := len(entries) - 1; i >= 0; i-- {
			entry := strings.TrimSpace(entries[i])
			if entry == "" {
				continue
			}
			if addr, ok := parseIP(entry); ok {
				return addr.String()
			}
			// The rightmost non-empty entry is malformed; ignore every entry
			// to its left and fall back to the socket address.
			return peer.String()
		}
	}

	return peer.String()
}
