package strictrefuse

import (
	"context"
	"github.com/coredns/caddy"
	"github.com/coredns/coredns/core/dnsserver"
	"github.com/coredns/coredns/plugin"
	"github.com/miekg/dns"
)

func init() {
	plugin.Register("strictrefuse", setup)
}

func setup(c *caddy.Controller) error {
	c.Next()
	if len(c.RemainingArgs()) != 0 {
		return plugin.Error("strictrefuse", c.ArgErr())
	}
	dnsserver.GetConfig(c).AddPlugin(func(next plugin.Handler) plugin.Handler {
		return &StrictRefuse{Next: next}
	})
	return nil
}

// StrictRefuse answers every query that reaches it with REFUSED and never
// forwards. It is imported after localzones/hosts so local names still answer.
type StrictRefuse struct {
	Next plugin.Handler
}

func (s *StrictRefuse) Name() string { return "strictrefuse" }

func (s *StrictRefuse) ServeDNS(ctx context.Context, w dns.ResponseWriter, r *dns.Msg) (int, error) {
	msg := new(dns.Msg)
	msg.SetReply(r)
	msg.Authoritative = false
	msg.Rcode = dns.RcodeRefused
	_ = w.WriteMsg(msg)
	return dns.RcodeRefused, nil
}
