package cachestats

import (
	"context"

	"github.com/coredns/caddy"
	"github.com/coredns/coredns/core/dnsserver"
	"github.com/coredns/coredns/plugin"
)

func init() {
	plugin.Register("cachestats", setup)
}

func setup(c *caddy.Controller) error {
	c.Next()
	if len(c.RemainingArgs()) != 0 {
		return plugin.Error("cachestats", c.ArgErr())
	}
	dnsserver.GetConfig(c).AddPlugin(func(next plugin.Handler) plugin.Handler {
		return NewCacheStats(next)
	})
	c.OnStartup(func() error {
		DefaultRecorder.Start(context.Background())
		return nil
	})
	return nil
}
