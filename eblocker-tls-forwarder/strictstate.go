package main

import (
	"encoding/json"
	"log"
	"os"
	"strings"
	"sync"
	"time"
)

const defaultStrictStatePath = "/opt/eblocker-icap/network/tor-strict.state"
const strictStateCacheTTL = time.Second

type strictStateFile struct {
	V             int                 `json:"v"`
	Generation    int64               `json:"generation"`
	UpdatedAt     string              `json:"updatedAt"`
	TorState      string              `json:"torState"`
	StrictDevices []strictDeviceEntry `json:"strictDevices"`
}

type strictDeviceEntry struct {
	ID  string   `json:"id"`
	IP4 []string `json:"ip4"`
	IP6 []string `json:"ip6"`
}

// strictStateCache loads strict device ids from the Java-written state file
// with a short mtime cache. Missing/invalid files leave this defense-in-depth
// header check empty (the firewall and Java exclusion stay primary) and only
// produce a rate-limited warning.
type strictStateCache struct {
	path     string
	ttl      time.Duration
	now      func() time.Time
	mu       sync.Mutex
	checked  bool
	lastStat time.Time
	modTime  time.Time
	size     int64
	devices  map[string]struct{}
	warnMu   sync.Mutex
	lastWarn map[string]time.Time
}

func newStrictStateCache(path string) *strictStateCache {
	return newStrictStateCacheWithTTL(path, strictStateCacheTTL)
}

func newStrictStateCacheWithTTL(path string, ttl time.Duration) *strictStateCache {
	if strings.TrimSpace(path) == "" {
		path = defaultStrictStatePath
	}
	if ttl <= 0 {
		ttl = strictStateCacheTTL
	}
	return &strictStateCache{
		path:     strings.TrimSpace(path),
		ttl:      ttl,
		now:      time.Now,
		devices:  make(map[string]struct{}),
		lastWarn: make(map[string]time.Time),
	}
}

func (c *strictStateCache) rateLimitedWarn(category, message string) {
	c.warnMu.Lock()
	now := c.now()
	if last, ok := c.lastWarn[category]; ok && now.Sub(last) < 30*time.Second {
		c.warnMu.Unlock()
		return
	}
	c.lastWarn[category] = now
	c.warnMu.Unlock()
	log.Printf("%s: %s", category, message)
}

func (c *strictStateCache) refresh() {
	if c == nil {
		return
	}
	c.mu.Lock()
	defer c.mu.Unlock()
	now := c.now()
	if c.checked && now.Sub(c.lastStat) < c.ttl {
		return
	}
	c.checked = true
	c.lastStat = now
	info, err := os.Stat(c.path)
	if err != nil {
		if os.IsNotExist(err) {
			c.rateLimitedWarn("strict-state-missing", "tor strict state file unavailable; firewall enforcement remains primary")
		} else {
			c.rateLimitedWarn("strict-state-unreadable", "tor strict state file could not be read; firewall enforcement remains primary")
		}
		c.devices = make(map[string]struct{})
		c.modTime = time.Time{}
		c.size = 0
		return
	}
	if info.Mode().IsRegular() && info.ModTime().Equal(c.modTime) && info.Size() == c.size {
		return
	}
	raw, err := os.ReadFile(c.path)
	if err != nil {
		c.rateLimitedWarn("strict-state-unreadable", "tor strict state file could not be read; firewall enforcement remains primary")
		c.devices = make(map[string]struct{})
		c.modTime = time.Time{}
		c.size = 0
		return
	}
	var state strictStateFile
	if err := json.Unmarshal(raw, &state); err != nil || state.V != 1 {
		c.rateLimitedWarn("strict-state-invalid", "tor strict state file is invalid; firewall enforcement remains primary")
		c.devices = make(map[string]struct{})
		c.modTime = info.ModTime()
		c.size = info.Size()
		return
	}
	devices := make(map[string]struct{})
	for _, device := range state.StrictDevices {
		id := strings.TrimSpace(device.ID)
		if id != "" {
			devices[id] = struct{}{}
		}
	}
	c.devices = devices
	c.modTime = info.ModTime()
	c.size = info.Size()
}

func (c *strictStateCache) IsStrictDevice(deviceID string) bool {
	if c == nil {
		return false
	}
	deviceID = strings.TrimSpace(deviceID)
	if deviceID == "" {
		return false
	}
	c.refresh()
	c.mu.Lock()
	defer c.mu.Unlock()
	_, found := c.devices[deviceID]
	return found
}
