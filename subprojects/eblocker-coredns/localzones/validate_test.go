package localzones

import (
	"net/netip"
	"strings"
	"testing"
)

func TestNormalizeZone(t *testing.T) {
	valid := map[string]string{
		"fritz.box":               "fritz.box.",
		"FRITZ.BOX.":              "fritz.box.",
		"lan.example.":            "lan.example.",
		"1.168.192.in-addr.arpa.": "1.168.192.in-addr.arpa.",
		"xn--bcher-kva.example":   "xn--bcher-kva.example.",
	}
	for input, want := range valid {
		got, err := NormalizeZone(input)
		if err != nil {
			t.Errorf("NormalizeZone(%q) unexpected error: %v", input, err)
		}
		if got != want {
			t.Errorf("NormalizeZone(%q) = %q, want %q", input, got, want)
		}
	}
	invalid := []string{"", ".", "..", "*", "*.fritz.box", "fritz.*.box", ".fritz.box", "fritz..box", "fritz box",
		"-fritz.box", "fritz-.box", "fritz_box.box", "fritz$box", strings.Repeat("a", 64) + ".box",
		strings.Repeat("abcdefghij.", 24) + "box"}
	for _, input := range invalid {
		if got, err := NormalizeZone(input); err == nil {
			t.Errorf("NormalizeZone(%q) = %q, expected error", input, got)
		}
	}
}

func TestValidateTarget(t *testing.T) {
	own := []netip.Addr{netip.MustParseAddr("192.168.1.2"), netip.MustParseAddr("fd00::2")}
	valid := []struct {
		addr  string
		port  int
		iface string
		want  string
	}{
		{"192.168.1.1", 53, "", "192.168.1.1:53"},
		{"10.0.0.1", 5353, "", "10.0.0.1:5353"},
		{"172.16.5.4", 0, "", "172.16.5.4:53"},
		{"fd00::1", 53, "", "[fd00::1]:53"},
		{"fe80::1", 53, "eth0", "[fe80::1%eth0]:53"},
		{"127.0.0.1", 5353, "", "127.0.0.1:5353"},
		{"::1", 5353, "", "[::1]:5353"},
	}
	for _, tc := range valid {
		target, err := ValidateTarget(tc.addr, tc.port, tc.iface, own)
		if err != nil {
			t.Errorf("ValidateTarget(%q, %d, %q) unexpected error: %v", tc.addr, tc.port, tc.iface, err)
		} else if target.Format() != tc.want {
			t.Errorf("ValidateTarget(%q, %d, %q) = %q, want %q", tc.addr, tc.port, tc.iface, target.Format(), tc.want)
		}
	}
	invalid := []struct {
		addr  string
		port  int
		iface string
		own   []netip.Addr
	}{
		{"", 53, "", own},
		{"8.8.8.8", 53, "", own},
		{"2001:4860:4860::8888", 53, "", own},
		{"2001:db8::1", 53, "", own},
		{"192.0.2.1", 53, "", own},
		{"169.254.1.1", 53, "", own},
		{"fe80::1", 53, "", own},
		{"fe80::1", 53, "bad iface", own},
		{"192.168.1.1", 53, "eth0", own},
		{"192.168.1.2", 53, "", own},
		{"fd00::2", 53, "", own},
		{"192.168.1.1", -1, "", own},
		{"192.168.1.1", 70000, "", own},
		{"127.0.0.1", 53, "", own},
		{"127.0.0.1", 5300, "", own},
		{"127.0.0.1", 5355, "", own},
		{"127.0.0.1", 5360, "", own},
		{"127.0.0.1", 5400, "", own},
		{"127.0.0.1", 9053, "", own},
		{"127.0.0.1", 3128, "", own},
		{"127.0.0.1", 7443, "", own},
		{"127.0.0.1", 3140, "", own},
		{"127.0.0.1", 12347, "", own},
		{"::1", 5354, "", own},
		{"0.0.0.0", 53, "", own},
		{"::", 53, "", own},
		{"224.0.0.1", 53, "", own},
		{"192.168.1.1%eth0", 53, "", own},
		{"[fd00::1]", 53, "", own},
		{"hostname", 53, "", own},
		{"::ffff:192.168.1.1", 53, "", own},
	}
	for _, tc := range invalid {
		if got, err := ValidateTarget(tc.addr, tc.port, tc.iface, tc.own); err == nil {
			t.Errorf("ValidateTarget(%q, %d, %q) = %v, expected error", tc.addr, tc.port, tc.iface, got)
		}
	}
}

func TestTargetFormatIPv6(t *testing.T) {
	target, err := ValidateTarget("fe80::1", 5353, "eth0", nil)
	if err != nil {
		t.Fatal(err)
	}
	if got, want := target.Format(), "[fe80::1%eth0]:5353"; got != want {
		t.Fatalf("got %q, want %q", got, want)
	}
}

func TestValidDescription(t *testing.T) {
	if err := ValidDescription("Router fritz.box"); err != nil {
		t.Fatal(err)
	}
	if err := ValidDescription(strings.Repeat("x", 201)); err == nil {
		t.Fatal("expected too long description to fail")
	}
	if err := ValidDescription("line1\nline2"); err == nil {
		t.Fatal("expected control characters to fail")
	}
}

func TestReservedLoopbackPortsIncludeStrictTorProbePorts(t *testing.T) {
	for _, port := range []int{9053, 12346, 12347} {
		if !IsReservedLoopbackPort(port) {
			t.Errorf("port %d must be reserved on loopback", port)
		}
		if _, err := ValidateTarget("127.0.0.1", port, "", nil); err == nil {
			t.Errorf("ValidateTarget 127.0.0.1:%d must be rejected", port)
		}
	}
	if IsReservedLoopbackPort(5301) {
		t.Error("port 5301 should remain allowed")
	}
}
