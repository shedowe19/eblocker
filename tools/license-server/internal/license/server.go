package license

import (
	"crypto/ed25519"
	"crypto/rand"
	"encoding/base64"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/netip"
	"path"
	"regexp"
	"strings"
	"sync"
	"time"
)

const (
	maxActivateBodyBytes   = 8 * 1024
	rateLimitFailures      = 10
	rateLimitWindow        = 5 * time.Minute
	defaultRotationSeconds = 60
	tokenVersion           = 1
	tokenKeyID             = "1"
	jtiBytes               = 16
)

var uuidPattern = regexp.MustCompile(`^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$`)

// Server implements the license service HTTP API for Developer Mode
// activation and health checks.
type Server struct {
	cfg             *Config
	priv            ed25519.PrivateKey
	secret          []byte
	rotationSeconds int
	trustedProxies  []netip.Prefix
	basePath        string
	now             func() time.Time
	limiter         *rateLimiter
	handler         http.Handler
}

// NewServer creates an activation HTTP server. cfg provides the rotation
// secret and rotation period, priv is the Ed25519 token signing key,
// trustedProxies lists IP addresses or CIDR prefixes whose forwarding headers
// are trusted, and basePath is the URL prefix (for example "/license").
func NewServer(cfg *Config, priv ed25519.PrivateKey, trustedProxies []string, basePath string) (*Server, error) {
	if cfg == nil {
		return nil, errors.New("license: nil config")
	}
	if len(priv) != ed25519.PrivateKeySize {
		return nil, fmt.Errorf("license: invalid signing key length %d", len(priv))
	}

	encodedSecret := strings.TrimSpace(cfg.RotationSecret)
	if encodedSecret == "" {
		return nil, errors.New("license: missing rotation secret")
	}
	secret, err := base64.StdEncoding.DecodeString(encodedSecret)
	if err != nil {
		return nil, fmt.Errorf("license: decode rotation secret: %w", err)
	}
	if len(secret) == 0 {
		return nil, errors.New("license: empty rotation secret")
	}

	proxies, err := parseTrustedProxies(trustedProxies)
	if err != nil {
		return nil, err
	}
	prefix, err := normalizeBasePath(basePath)
	if err != nil {
		return nil, err
	}

	rotationSeconds := cfg.RotationSeconds
	if rotationSeconds <= 0 {
		rotationSeconds = defaultRotationSeconds
	}

	s := &Server{
		cfg:             cfg,
		priv:            priv,
		secret:          secret,
		rotationSeconds: rotationSeconds,
		trustedProxies:  proxies,
		basePath:        prefix,
		now:             time.Now,
		limiter:         newRateLimiter(rateLimitFailures, rateLimitWindow),
	}

	mux := http.NewServeMux()
	mux.HandleFunc("POST "+prefix+"/api/v1/developer/activate", s.handleActivate)
	mux.HandleFunc("GET "+prefix+"/healthz", s.handleHealthz)
	s.handler = mux

	return s, nil
}

// Handler returns the HTTP handler serving all license service routes.
func (s *Server) Handler() http.Handler {
	return s.handler
}

type activateRequest struct {
	Key        string `json:"key"`
	DeviceID   string `json:"deviceId"`
	DeviceName string `json:"deviceName"`
	AppVersion string `json:"appVersion"`
}

func (s *Server) handleHealthz(w http.ResponseWriter, r *http.Request) {
	writeJSON(w, http.StatusOK, map[string]string{"status": "ok"})
}

func (s *Server) handleActivate(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Cache-Control", "no-store")

	now := s.now()
	ip := s.clientIP(r)
	if s.limiter.blocked(ip, now) {
		writeJSON(w, http.StatusTooManyRequests, map[string]string{"error": "rate_limited"})
		return
	}

	req, err := decodeActivateRequest(w, r)
	if err != nil {
		s.limiter.recordFailure(ip, now)
		writeJSON(w, http.StatusBadRequest, map[string]string{"error": "invalid_request"})
		return
	}

	key := strings.ToUpper(strings.TrimSpace(req.Key))
	if key == "" || !isUUID(req.DeviceID) {
		s.limiter.recordFailure(ip, now)
		writeJSON(w, http.StatusBadRequest, map[string]string{"error": "invalid_request"})
		return
	}
	if !ValidateCode(s.secret, key, now, s.rotationSeconds) {
		s.limiter.recordFailure(ip, now)
		writeJSON(w, http.StatusBadRequest, map[string]string{"error": "invalid_key"})
		return
	}

	var rawJti [jtiBytes]byte
	if _, err := rand.Read(rawJti[:]); err != nil {
		writeJSON(w, http.StatusServiceUnavailable, map[string]string{"error": "internal_error"})
		return
	}
	claims := TokenClaims{
		V:        tokenVersion,
		Kid:      tokenKeyID,
		DeviceID: req.DeviceID,
		Iat:      now.Unix(),
		Jti:      hex.EncodeToString(rawJti[:]),
	}
	token, err := SignToken(s.priv, claims)
	if err != nil {
		writeJSON(w, http.StatusServiceUnavailable, map[string]string{"error": "internal_error"})
		return
	}
	writeJSON(w, http.StatusOK, map[string]string{"token": token})
}

func decodeActivateRequest(w http.ResponseWriter, r *http.Request) (activateRequest, error) {
	var req activateRequest
	r.Body = http.MaxBytesReader(w, r.Body, maxActivateBodyBytes)
	dec := json.NewDecoder(r.Body)
	dec.DisallowUnknownFields()
	if err := dec.Decode(&req); err != nil {
		return req, err
	}
	if err := dec.Decode(&struct{}{}); err != io.EOF {
		if err == nil {
			err = errors.New("trailing JSON value")
		}
		return req, err
	}
	return req, nil
}

func writeJSON(w http.ResponseWriter, status int, payload any) {
	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(status)
	_ = json.NewEncoder(w).Encode(payload)
}

func isUUID(value string) bool {
	return uuidPattern.MatchString(value)
}

func parseTrustedProxies(entries []string) ([]netip.Prefix, error) {
	var prefixes []netip.Prefix
	for _, raw := range entries {
		entry := strings.TrimSpace(raw)
		if entry == "" {
			continue
		}
		if strings.Contains(entry, "/") {
			prefix, err := netip.ParsePrefix(entry)
			if err != nil || !prefix.IsValid() {
				return nil, fmt.Errorf("license: invalid trusted proxy %q", raw)
			}
			prefixes = append(prefixes, prefix.Masked())
			continue
		}
		addr, err := netip.ParseAddr(entry)
		if err != nil {
			return nil, fmt.Errorf("license: invalid trusted proxy %q", raw)
		}
		addr = addr.Unmap()
		prefixes = append(prefixes, netip.PrefixFrom(addr, addr.BitLen()))
	}
	return prefixes, nil
}

func normalizeBasePath(raw string) (string, error) {
	base := strings.TrimSpace(raw)
	if base == "" || base == "/" {
		return "", nil
	}
	if strings.ContainsAny(base, "?#") {
		return "", fmt.Errorf("license: invalid base path %q", raw)
	}
	if !strings.HasPrefix(base, "/") {
		base = "/" + base
	}
	base = path.Clean(base)
	if base == "/" || base == "." {
		return "", nil
	}
	return base, nil
}

func (s *Server) isTrustedProxy(addr netip.Addr) bool {
	for _, prefix := range s.trustedProxies {
		if prefix.Contains(addr) {
			return true
		}
	}
	return false
}

// clientIP returns the address used for rate limiting. Forwarding headers are
// only honored when the socket peer is loopback or a configured trusted proxy.
func (s *Server) clientIP(r *http.Request) string {
	peer := remoteIP(r.RemoteAddr)
	if !peer.IsValid() {
		return r.RemoteAddr
	}
	if !peer.IsLoopback() && !s.isTrustedProxy(peer) {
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

func remoteIP(remoteAddr string) netip.Addr {
	addr, ok := parseIP(remoteAddr)
	if !ok {
		return netip.Addr{}
	}
	return addr
}

func parseIP(raw string) (netip.Addr, bool) {
	value := strings.TrimSpace(raw)
	if value == "" {
		return netip.Addr{}, false
	}
	if addr, err := netip.ParseAddr(value); err == nil {
		return addr.Unmap(), true
	}
	host, _, err := net.SplitHostPort(value)
	if err != nil {
		return netip.Addr{}, false
	}
	addr, err := netip.ParseAddr(strings.Trim(host, "[]"))
	if err != nil {
		return netip.Addr{}, false
	}
	return addr.Unmap(), true
}

type rateLimiter struct {
	mu      sync.Mutex
	windows map[string]*failureWindow
	limit   int
	window  time.Duration
}

type failureWindow struct {
	start    time.Time
	failures int
}

func newRateLimiter(limit int, window time.Duration) *rateLimiter {
	return &rateLimiter{
		windows: make(map[string]*failureWindow),
		limit:   limit,
		window:  window,
	}
}

func (l *rateLimiter) blocked(ip string, now time.Time) bool {
	l.mu.Lock()
	defer l.mu.Unlock()

	w, ok := l.windows[ip]
	if !ok {
		return false
	}
	if !now.Before(w.start.Add(l.window)) {
		delete(l.windows, ip)
		return false
	}
	return w.failures >= l.limit
}

func (l *rateLimiter) recordFailure(ip string, now time.Time) {
	l.mu.Lock()
	defer l.mu.Unlock()

	w, ok := l.windows[ip]
	if !ok || !now.Before(w.start.Add(l.window)) {
		l.windows[ip] = &failureWindow{start: now, failures: 1}
	} else {
		w.failures++
	}

	if len(l.windows) > 4096 {
		l.pruneLocked(now)
	}
}

func (l *rateLimiter) pruneLocked(now time.Time) {
	for ip, w := range l.windows {
		if !now.Before(w.start.Add(l.window)) {
			delete(l.windows, ip)
		}
	}
}
