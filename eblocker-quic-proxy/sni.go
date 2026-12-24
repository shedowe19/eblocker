package main

import (
	"crypto/tls"
	"fmt"
	"net"
	"net/netip"
	"strconv"
	"strings"
)

// TLS extension IDs that indicate Encrypted ClientHello (0xfe0d, as defined by
// extensionEncryptedClientHello in Go 1.26 crypto/tls, plus the legacy draft ID
// 0xff50). The proxy does not terminate ECH, so such handshakes are rejected and
// the client can fall back to TCP/TLS where Squid performs the TLS interception
// and filtering.
const (
	echExtensionID       uint16 = 0xfe0d
	legacyECHExtensionID uint16 = 0xff50
)

// normalizeDNSName validates an ASCII DNS hostname and returns its canonical
// lower-case form without a trailing dot. IP literals, numeric-only top-level
// labels, empty labels, invalid characters and overlong names are rejected.
func normalizeDNSName(raw string) (string, error) {
	if raw == "" {
		return "", fmt.Errorf("empty DNS name")
	}
	if strings.TrimSpace(raw) != raw {
		return "", fmt.Errorf("DNS name contains leading or trailing whitespace")
	}
	name := raw
	if strings.HasSuffix(name, ".") {
		name = strings.TrimSuffix(name, ".")
	}
	if name == "" {
		return "", fmt.Errorf("empty DNS name")
	}
	if len(name) > 253 {
		return "", fmt.Errorf("DNS name too long")
	}
	if strings.Contains(name, ":") {
		return "", fmt.Errorf("IP literal or port is not allowed in DNS name")
	}
	if net.ParseIP(name) != nil {
		return "", fmt.Errorf("IP literal is not allowed as DNS name")
	}
	labels := strings.Split(name, ".")
	for _, label := range labels {
		if len(label) == 0 {
			return "", fmt.Errorf("empty DNS label")
		}
		if len(label) > 63 {
			return "", fmt.Errorf("DNS label too long")
		}
		if label[0] == '-' || label[len(label)-1] == '-' {
			return "", fmt.Errorf("DNS label starts or ends with hyphen")
		}
		for i := 0; i < len(label); i++ {
			c := label[i]
			switch {
			case c >= 'a' && c <= 'z':
			case c >= 'A' && c <= 'Z':
			case c >= '0' && c <= '9':
			case c == '-':
			default:
				return "", fmt.Errorf("invalid character in DNS name")
			}
		}
	}
	last := labels[len(labels)-1]
	allDigits := true
	for i := 0; i < len(last); i++ {
		if last[i] < '0' || last[i] > '9' {
			allDigits = false
			break
		}
	}
	if allDigits {
		return "", fmt.Errorf("numeric top-level label is not a valid DNS name")
	}
	return strings.ToLower(name), nil
}

// hostFromAuthority parses an HTTP :authority / Host value and returns the
// normalized DNS hostname. Only port 443 (explicit or implicit) is accepted,
// because the transparent proxy intercepts HTTPS on port 443 and never acts as
// a general-purpose TCP/QUIC relay.
func hostFromAuthority(raw string) (string, error) {
	if raw == "" {
		return "", fmt.Errorf("empty authority")
	}
	if strings.TrimSpace(raw) != raw {
		return "", fmt.Errorf("authority contains whitespace")
	}
	if strings.ContainsAny(raw, "/\\?#@") {
		return "", fmt.Errorf("authority contains invalid delimiter")
	}
	host := raw
	if strings.Contains(raw, ":") {
		if strings.HasPrefix(raw, "[") {
			return "", fmt.Errorf("IPv6 literal is not allowed as authority")
		}
		h, port, err := net.SplitHostPort(raw)
		if err != nil {
			return "", fmt.Errorf("invalid authority: %w", err)
		}
		p, err := strconv.Atoi(port)
		if err != nil || p < 1 || p > 65535 {
			return "", fmt.Errorf("invalid authority port")
		}
		if p != 443 {
			return "", fmt.Errorf("authority port %d is not supported", p)
		}
		host = h
	}
	if host == "" {
		return "", fmt.Errorf("empty authority host")
	}
	if strings.Contains(host, "[") || strings.Contains(host, "]") {
		return "", fmt.Errorf("IP literal is not allowed as authority")
	}
	return normalizeDNSName(host)
}

// validateClientHelloSNI returns the canonical SNI or an error. Missing SNI,
// IP literals, malformed names and legacy ECH (draft extension 0xff50) are
// rejected. Modern ECH (0xfe0d) is handled by crypto/tls before this callback:
// unknown ECH configs are rejected with retry_configs (RFC 9849), and retried
// ClientHellos are decrypted so this callback sees the inner SNI.
func validateClientHelloSNI(ch *tls.ClientHelloInfo) (string, error) {
	if ch == nil {
		return "", fmt.Errorf("missing ClientHello")
	}
	for _, ext := range ch.Extensions {
		if ext == legacyECHExtensionID {
			return "", fmt.Errorf("legacy encrypted ClientHello is not supported")
		}
	}
	if ch.ServerName == "" {
		return "", fmt.Errorf("missing SNI")
	}
	return normalizeDNSName(ch.ServerName)
}

// clientIPFromRemoteAddr extracts the client IP without a port from a
// host:port RemoteAddr. IPv4-mapped IPv6 addresses are normalized to IPv4.
func clientIPFromRemoteAddr(remote string) (string, error) {
	host, _, err := net.SplitHostPort(remote)
	if err != nil {
		return "", fmt.Errorf("invalid remote address: %w", err)
	}
	addr, err := netip.ParseAddr(host)
	if err != nil {
		return "", fmt.Errorf("invalid remote IP: %w", err)
	}
	addr = addr.Unmap()
	if addr.Zone() != "" {
		addr = addr.WithZone("")
	}
	return addr.String(), nil
}
