package localzones

import (
	"fmt"
	"net"
	"net/netip"
	"strconv"

	"github.com/coredns/caddy"
	"github.com/coredns/coredns/core/dnsserver"
	"github.com/coredns/coredns/plugin"
)

func init() {
	plugin.Register("localzones", setup)
}

func setup(c *caddy.Controller) error {
	c.Next() // 'localzones'
	if len(c.RemainingArgs()) != 0 {
		return plugin.Error("localzones", c.ArgErr())
	}

	var rules []ViewRule
	seen := make(map[string]bool)
	filterAction := "pass"
	filterService := defaultFilterService
	filterConfigured := false
	configured := false

	for c.NextBlock() {
		configured = true
		switch c.Val() {
		case "filter":
			if filterConfigured {
				return plugin.Error("localzones", c.Err("duplicate filter option"))
			}
			args := c.RemainingArgs()
			if len(args) < 1 || len(args) > 2 {
				return plugin.Error("localzones", c.ArgErr())
			}
			action := args[0]
			if action != "pass" && action != "deny" && action != "allow" {
				return plugin.Error("localzones", c.Errf("invalid filter action %q", action))
			}
			filterAction = action
			if len(args) == 2 {
				if err := validateFilterService(args[1]); err != nil {
					return plugin.Error("localzones", err)
				}
				filterService = args[1]
			}
			filterConfigured = true
		case "rule":
			args := c.RemainingArgs()
			if len(args) < 3 || len(args) > 4 {
				return plugin.Error("localzones", c.ArgErr())
			}
			zone, err := NormalizeZone(args[0])
			if err != nil {
				return plugin.Error("localzones", fmt.Errorf("invalid zone %q: %w", args[0], err))
			}
			port, err := strconv.Atoi(args[2])
			if err != nil {
				return plugin.Error("localzones", fmt.Errorf("invalid port %q", args[2]))
			}
			iface := ""
			if len(args) == 4 {
				iface = args[3]
			}
			target, err := ValidateTarget(args[1], port, iface, nil)
			if err != nil {
				return plugin.Error("localzones", fmt.Errorf("invalid target for zone %q: %w", zone, err))
			}
			if seen[zone] {
				return plugin.Error("localzones", fmt.Errorf("duplicate zone %q", zone))
			}
			seen[zone] = true
			rules = append(rules, ViewRule{
				Zone:      zone,
				Target:    target.Addr.String(),
				Addr:      target.Addr,
				Port:      target.Port,
				Interface: target.Interface,
			})
		case "deny":
			args := c.RemainingArgs()
			if len(args) != 1 {
				return plugin.Error("localzones", c.ArgErr())
			}
			zone, err := NormalizeZone(args[0])
			if err != nil {
				return plugin.Error("localzones", fmt.Errorf("invalid zone %q: %w", args[0], err))
			}
			if seen[zone] {
				return plugin.Error("localzones", fmt.Errorf("duplicate zone %q", zone))
			}
			seen[zone] = true
			rules = append(rules, ViewRule{Zone: zone, Deny: true})
		default:
			return plugin.Error("localzones", c.Errf("unknown property %q", c.Val()))
		}
	}
	if !configured || len(rules) == 0 {
		return plugin.Error("localzones", c.Err("localzones requires at least one rule or deny entry"))
	}

	stats := NewRedisStatsRecorder()
	dnsserver.GetConfig(c).AddPlugin(func(next plugin.Handler) plugin.Handler {
		return NewLocalZones(next, rules, filterAction, filterService, stats)
	})
	c.OnStartup(func() error {
		stats.Start()
		return nil
	})
	c.OnShutdown(func() error {
		stats.Stop()
		return nil
	})
	return nil
}

func validateFilterService(service string) error {
	host, portString, err := net.SplitHostPort(service)
	if err != nil {
		return fmt.Errorf("invalid filter service %q", service)
	}
	port, err := strconv.Atoi(portString)
	if err != nil || port < 1 || port > 65535 {
		return fmt.Errorf("invalid filter service port in %q", service)
	}
	if host == "localhost" {
		return nil
	}
	ip, err := netip.ParseAddr(host)
	if err != nil || !ip.IsLoopback() {
		return fmt.Errorf("filter service must be on loopback: %q", service)
	}
	return nil
}
