package localzones

import (
	"fmt"
	"net"
	"net/netip"
	"regexp"
	"strconv"
	"strings"
)

const (
	DefaultPort       = 53
	maxZoneNameLength = 253
)

var interfacePattern = regexp.MustCompile(`^[A-Za-z0-9_.-]{1,15}$`)

// NormalizeZone validates a DNS zone name and returns its canonical form:
// lower case, fully qualified, with exactly one trailing dot. Root, wildcard,
// empty and non-LDH labels are rejected.
func NormalizeZone(raw string) (string, error) {
	if raw == "" {
		return "", fmt.Errorf("zone is required")
	}
	if strings.ContainsAny(raw, " \t\r\n") {
		return "", fmt.Errorf("zone must not contain whitespace")
	}
	if raw == "." {
		return "", fmt.Errorf("root zone is not allowed")
	}
	if strings.Contains(raw, "*") {
		return "", fmt.Errorf("wildcards are not allowed in zones")
	}
	name := strings.ToLower(raw)
	if strings.HasPrefix(name, ".") {
		return "", fmt.Errorf("zone must not start with a dot")
	}
	if strings.HasSuffix(name, ".") {
		name = name[:len(name)-1]
	}
	if name == "" || strings.HasSuffix(name, ".") {
		return "", fmt.Errorf("zone must not contain empty labels")
	}
	if len(name) > maxZoneNameLength {
		return "", fmt.Errorf("zone is too long (maximum %d characters)", maxZoneNameLength)
	}
	labels := strings.Split(name, ".")
	for _, label := range labels {
		if len(label) == 0 {
			return "", fmt.Errorf("zone must not contain empty labels")
		}
		if len(label) > 63 {
			return "", fmt.Errorf("zone label is too long (maximum 63 characters)")
		}
		if !isASCIIAlnum(label[0]) || !isASCIIAlnum(label[len(label)-1]) {
			return "", fmt.Errorf("zone labels must start and end with a letter or digit")
		}
		for i := 1; i < len(label)-1; i++ {
			c := label[i]
			if !isASCIIAlnum(c) && c != '-' {
				return "", fmt.Errorf("zone contains invalid characters")
			}
		}
	}
	return name + ".", nil
}

func isASCIIAlnum(c byte) bool {
	return (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
}

// ValidInterfaceName validates a Linux interface name used as scope for an
// IPv6 link-local resolver target.
func ValidInterfaceName(name string) bool {
	return interfacePattern.MatchString(name)
}

// ValidDescription validates the optional free-text rule description. It is
// never written to a generated Corefile.
func ValidDescription(description string) error {
	if len([]rune(description)) > 200 {
		return fmt.Errorf("description is too long (maximum 200 characters)")
	}
	for _, r := range description {
		if r < 0x20 || r == 0x7f {
			return fmt.Errorf("description contains control characters")
		}
	}
	return nil
}

// ParseTargetAddress parses a bare IPv4 or IPv6 address without brackets,
// port or zone identifier.
func ParseTargetAddress(raw string) (netip.Addr, error) {
	if raw == "" {
		return netip.Addr{}, fmt.Errorf("target address is required")
	}
	if strings.ContainsAny(raw, "%[]/ \t\r\n,") {
		return netip.Addr{}, fmt.Errorf("target address must be a bare IP address")
	}
	addr, err := netip.ParseAddr(raw)
	if err != nil || !addr.IsValid() || addr.Zone() != "" {
		return netip.Addr{}, fmt.Errorf("target address is not a valid IP address")
	}
	if addr.Is4In6() {
		return netip.Addr{}, fmt.Errorf("IPv4-mapped IPv6 target addresses are not allowed")
	}
	return addr.Unmap(), nil
}

// Target is a validated local zone resolver endpoint.
type Target struct {
	Addr      netip.Addr
	Port      uint16
	Interface string
}

// ValidateTarget validates the resolver target. Only internal resolver
// addresses are accepted: RFC1918 IPv4, IPv6 ULA, IPv6 link-local (with a
// mandatory interface) and loopback (except eBlocker's own service ports).
// Public, unspecified, multicast and IPv4 link-local addresses are rejected.
func ValidateTarget(addrRaw string, port int, iface string, ownIPs []netip.Addr) (Target, error) {
	addr, err := ParseTargetAddress(addrRaw)
	if err != nil {
		return Target{}, err
	}
	if port == 0 {
		port = DefaultPort
	}
	if port < 1 || port > 65535 {
		return Target{}, fmt.Errorf("port must be between 1 and 65535")
	}
	linkLocal := addr.Is6() && addr.IsLinkLocalUnicast()
	if addr.Is4() {
		if !(addr.IsPrivate() || addr.IsLoopback()) {
			return Target{}, fmt.Errorf("target address must be an internal RFC1918 or loopback address")
		}
	} else {
		if !(addr.IsPrivate() || addr.IsLoopback() || linkLocal) {
			return Target{}, fmt.Errorf("target address must be an internal ULA, IPv6 link-local or loopback address")
		}
	}
	if linkLocal {
		if iface == "" {
			return Target{}, fmt.Errorf("interface is required for IPv6 link-local target addresses")
		}
		if !ValidInterfaceName(iface) {
			return Target{}, fmt.Errorf("interface name is invalid")
		}
	} else if iface != "" {
		return Target{}, fmt.Errorf("interface is only allowed for IPv6 link-local target addresses")
	}
	for _, own := range ownIPs {
		if !own.IsValid() {
			continue
		}
		own = own.Unmap()
		if own == addr {
			return Target{}, fmt.Errorf("target address must not be an eBlocker address")
		}
	}
	if addr.IsLoopback() && IsReservedLoopbackPort(port) {
		return Target{}, fmt.Errorf("target port %d on loopback is reserved for an eBlocker service", port)
	}
	return Target{Addr: addr, Port: uint16(port), Interface: iface}, nil
}

// IsReservedLoopbackPort reports whether a loopback target port belongs to an
// eBlocker listener, internal resolver or local service and must therefore not
// be used as local zone target (would create direct loops or SSRF).
func IsReservedLoopbackPort(port int) bool {
	switch port {
	case 53, 80, 443, 1194, 1344, 3000, 3001, 3002, 3003, 3004,
		3128, 3130, 3132, 3140, 3443, 5300, 5354, 5355, 6379, 7443,
		7777, 9000, 9051, 9053, 12346, 12347:
		return true
	}
	// DoT/DoH upstream listeners (5360+) and plain DNSSEC aggregator (5400+).
	return port >= 5360 && port <= 5415
}

// FormatTarget returns a canonical host:port string suitable for DNS
// clients. IPv6 link-local targets include their interface scope.
func (t Target) Format() string {
	host := t.Addr.String()
	if t.Addr.Is6() && t.Interface != "" {
		host += "%" + t.Interface
	}
	return net.JoinHostPort(host, strconv.Itoa(int(t.Port)))
}
