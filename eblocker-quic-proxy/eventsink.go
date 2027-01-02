package main

import (
	"context"
	"encoding/json"
	"net"
	"net/netip"
	"os"
	"strings"
	"sync"
	"sync/atomic"
	"time"
)

const (
	defaultDeviceEventsSocket = "/run/eblocker-icap/device-events.sock"
	defaultDeviceEventsState  = "/run/eblocker-icap/device-analysis-active.json"

	eventSinkQueueCapacity    = 256
	eventSinkBatchSize        = 16
	eventSinkGatePollInterval = 100 * time.Millisecond
	eventSinkHeartbeatEvery   = 2 * time.Second
	eventSinkGateMaxAge       = 15 * time.Second
	eventSinkDialTimeout      = 150 * time.Millisecond
	eventSinkWriteTimeout     = 250 * time.Millisecond
)

type sinkEventPayload struct {
	TS        string `json:"ts"`
	Stage     string `json:"stage"`
	Domain    string `json:"domain,omitempty"`
	Port      int    `json:"port"`
	Transport string `json:"transport"`
	LatencyMs *int64 `json:"latencyMs,omitempty"`
	Decision  string `json:"decision"`
}

type sinkEnvelope struct {
	V        int                `json:"v"`
	Source   string             `json:"source"`
	Type     string             `json:"type,omitempty"`
	DeviceID string             `json:"deviceId,omitempty"`
	ClientIP string             `json:"clientIp,omitempty"`
	Dropped  int                `json:"dropped,omitempty"`
	Events   []sinkEventPayload `json:"events,omitempty"`
}

type sinkEvent struct {
	attribution string
	payload     sinkEventPayload
}

type sinkGateFile struct {
	V         int       `json:"v"`
	UpdatedAt time.Time `json:"updatedAt"`
	Devices   []string  `json:"devices"`
}

type sinkStats struct {
	Dropped         int64
	InactiveDropped int64
	Failed          int64
	Sent            int64
	EventsSent      int64
	Heartbeats      int64
}

// deviceEventSink is a bounded, fail-open, metadata-only local event sink.
// It writes newline-free JSON envelopes to a 0600 Unix domain socket owned by
// icapserver. The hot path only performs a map lookup and a non-blocking
// channel send; all dialing, gate polling and batching happen on background
// goroutines. The registration file lists active DEVICE_ANALYSIS run devices
// and recording-enabled devices (ids only); the sink stays inert unless a
// device is listed (for deviceId sources) or any gate is active (for clientIp
// sources).
type deviceEventSink struct {
	source          string
	attributionKind string
	socketPath      string
	statePath       string
	disabled        bool
	now             func() time.Time
	dial            func(ctx context.Context, network, addr string) (net.Conn, error)

	queue     chan sinkEvent
	stopCh    chan struct{}
	stopOnce  sync.Once
	wg        sync.WaitGroup
	closed    atomic.Bool
	dropped   atomic.Int64
	inactive  atomic.Int64
	failed    atomic.Int64
	sent      atomic.Int64
	events    atomic.Int64
	heartbeat atomic.Int64

	gateMu        sync.RWMutex
	activeDevices map[string]struct{}
	captureActive bool

	dropMu         sync.Mutex
	pendingDropped map[string]int
}

func newDeviceEventSink(source, socketPath, statePath string) *deviceEventSink {
	return newDeviceEventSinkWithDial(source, socketPath, statePath,
		(&net.Dialer{Timeout: eventSinkDialTimeout}).DialContext)
}

func newDeviceEventSinkWithDial(source, socketPath, statePath string,
	dial func(ctx context.Context, network, addr string) (net.Conn, error)) *deviceEventSink {
	s := &deviceEventSink{
		source:          source,
		attributionKind: "deviceId",
		socketPath:      strings.TrimSpace(socketPath),
		statePath:       strings.TrimSpace(statePath),
		now:             time.Now,
		queue:           make(chan sinkEvent, eventSinkQueueCapacity),
		stopCh:          make(chan struct{}),
		activeDevices:   make(map[string]struct{}),
		pendingDropped:  make(map[string]int),
	}
	if source == "quic-proxy" {
		s.attributionKind = "clientIp"
	}
	if s.socketPath == "" {
		s.disabled = true
		return s
	}
	if dial != nil {
		s.dial = dial
	} else {
		s.dial = (&net.Dialer{Timeout: eventSinkDialTimeout}).DialContext
	}
	s.pollGate()
	s.wg.Add(2)
	go s.runGate()
	go s.runWorker()
	return s
}

// RecordEvent enqueues one metadata-only event. It never blocks on the
// socket or on a slow/absent receiver.
func (s *deviceEventSink) RecordEvent(attribution, stage, domain string, port int, transport string,
	latencyMs *int64, decision string) {
	if s == nil || s.disabled || s.closed.Load() {
		return
	}
	attr := s.sanitizeAttribution(attribution)
	if attr == "" {
		s.inactive.Add(1)
		return
	}
	host := ""
	if domain != "" {
		host = sanitizeSinkHost(domain)
		if host == "" {
			return
		}
	}
	if !s.isActive(attr) {
		s.inactive.Add(1)
		return
	}
	payload := sinkEventPayload{
		TS:        s.now().UTC().Format("2006-01-02T15:04:05.000Z"),
		Stage:     stage,
		Domain:    host,
		Port:      port,
		Transport: transport,
		LatencyMs: latencyMs,
		Decision:  decision,
	}
	select {
	case s.queue <- sinkEvent{attribution: attr, payload: payload}:
	default:
		s.dropped.Add(1)
		s.addPendingDropped(attr, 1)
	}
}

func (s *deviceEventSink) RecordTLSHandshake(deviceID, domain string, port int, transport string,
	latencyMs *int64, decision string) {
	s.RecordEvent(deviceID, "TLS_HANDSHAKE", domain, port, transport, latencyMs, decision)
}

func (s *deviceEventSink) RecordQuic(deviceID, domain string, port int, transport string,
	latencyMs *int64, decision string) {
	s.RecordEvent(deviceID, "QUIC", domain, port, transport, latencyMs, decision)
}

func (s *deviceEventSink) Stats() sinkStats {
	if s == nil {
		return sinkStats{}
	}
	return sinkStats{
		Dropped:         s.dropped.Load(),
		InactiveDropped: s.inactive.Load(),
		Failed:          s.failed.Load(),
		Sent:            s.sent.Load(),
		EventsSent:      s.events.Load(),
		Heartbeats:      s.heartbeat.Load(),
	}
}

func (s *deviceEventSink) Close() {
	if s == nil || s.disabled {
		return
	}
	s.stopOnce.Do(func() {
		s.closed.Store(true)
		close(s.stopCh)
	})
	s.wg.Wait()
}

func (s *deviceEventSink) sanitizeAttribution(raw string) string {
	raw = strings.TrimSpace(raw)
	if raw == "" || len(raw) > 128 {
		return ""
	}
	if s.attributionKind == "clientIp" {
		addr, err := netip.ParseAddr(raw)
		if err != nil {
			return ""
		}
		if addr.Zone() != "" {
			return ""
		}
		return addr.Unmap().String()
	}
	for i := 0; i < len(raw); i++ {
		c := raw[i]
		allowed := (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') ||
			c == '.' || c == '_' || c == '-' || c == ':'
		if !allowed {
			return ""
		}
	}
	return raw
}

func sanitizeSinkHost(raw string) string {
	raw = strings.ToLower(strings.TrimSpace(raw))
	if raw == "" || len(raw) > 253 {
		return ""
	}
	if strings.Contains(raw, "://") || strings.ContainsAny(raw, "/?#@\\ \t\r\n") {
		return ""
	}
	raw = strings.TrimSuffix(raw, ".")
	if raw == "" {
		return ""
	}
	labels := strings.Split(raw, ".")
	for _, label := range labels {
		if len(label) == 0 || len(label) > 63 {
			return ""
		}
		for i := 0; i < len(label); i++ {
			c := label[i]
			ok := (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '-' || c == '_'
			if !ok {
				return ""
			}
		}
	}
	return raw
}

func (s *deviceEventSink) isActive(attribution string) bool {
	s.gateMu.RLock()
	defer s.gateMu.RUnlock()
	if !s.captureActive {
		return false
	}
	if s.attributionKind == "clientIp" {
		return true
	}
	_, ok := s.activeDevices[attribution]
	return ok
}

// pollGate reloads the active-run registration file. Returns whether capture
// is active and whether the device set changed.
func (s *deviceEventSink) pollGate() (bool, bool) {
	devices := make(map[string]struct{})
	active := false
	raw, err := os.ReadFile(s.statePath)
	if err == nil {
		var gate sinkGateFile
		if json.Unmarshal(raw, &gate) == nil && gate.V == 1 {
			age := s.now().Sub(gate.UpdatedAt)
			if age <= eventSinkGateMaxAge && age >= -eventSinkGateMaxAge {
				for _, id := range gate.Devices {
					trimmed := strings.TrimSpace(id)
					if trimmed != "" && len(trimmed) <= 128 && isSinkToken(trimmed) {
						devices[trimmed] = struct{}{}
					}
				}
				active = len(devices) > 0
			}
		}
	}
	s.gateMu.Lock()
	changed := len(devices) != len(s.activeDevices)
	if !changed {
		for id := range devices {
			if _, ok := s.activeDevices[id]; !ok {
				changed = true
				break
			}
		}
	}
	s.activeDevices = devices
	s.captureActive = active
	s.gateMu.Unlock()
	return active, changed
}

func isSinkToken(value string) bool {
	for i := 0; i < len(value); i++ {
		c := value[i]
		allowed := (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') ||
			c == '.' || c == '_' || c == '-' || c == ':'
		if !allowed {
			return false
		}
	}
	return true
}

func (s *deviceEventSink) runGate() {
	defer s.wg.Done()
	var lastHeartbeatAttempt time.Time
	lastActive := false
	active, changed := s.pollGate()
	for {
		now := s.now()
		if active {
			needHeartbeat := !lastActive || changed || lastHeartbeatAttempt.IsZero() ||
				now.Sub(lastHeartbeatAttempt) >= eventSinkHeartbeatEvery
			if needHeartbeat {
				lastHeartbeatAttempt = now
				if s.sendHeartbeat() {
					s.heartbeat.Add(1)
				}
			}
		} else {
			lastHeartbeatAttempt = time.Time{}
		}
		lastActive = active
		select {
		case <-s.stopCh:
			return
		case <-time.After(eventSinkGatePollInterval):
			active, changed = s.pollGate()
		}
	}
}

func (s *deviceEventSink) sendHeartbeat() bool {
	env := sinkEnvelope{V: 1, Source: s.source, Type: "heartbeat"}
	return s.sendEnvelope(env)
}

func (s *deviceEventSink) runWorker() {
	defer s.wg.Done()
	pending := make([]sinkEvent, 0, eventSinkBatchSize)
	for {
		if len(pending) == 0 {
			select {
			case ev := <-s.queue:
				pending = append(pending, ev)
			case <-s.stopCh:
				return
			}
		}
		// Collect a bounded batch without blocking the producer.
	drain:
		for len(pending) < eventSinkBatchSize*2 {
			select {
			case ev := <-s.queue:
				pending = append(pending, ev)
			default:
				break drain
			}
		}
		first := pending[0]
		batch := []sinkEvent{first}
		rest := pending[1:]
		consumed := 0
		for consumed < len(rest) && len(batch) < eventSinkBatchSize &&
			rest[consumed].attribution == first.attribution {
			batch = append(batch, rest[consumed])
			consumed++
		}
		pending = append([]sinkEvent(nil), rest[consumed:]...)
		s.sendBatch(first.attribution, batch)
	}
}

func (s *deviceEventSink) sendBatch(attribution string, batch []sinkEvent) {
	if len(batch) == 0 {
		return
	}
	if !s.isActive(attribution) {
		s.inactive.Add(int64(len(batch)))
		return
	}
	dropped := s.peekPendingDropped(attribution)
	env := sinkEnvelope{
		V:       1,
		Source:  s.source,
		Dropped: dropped,
		Events:  make([]sinkEventPayload, 0, len(batch)),
	}
	if s.attributionKind == "clientIp" {
		env.ClientIP = attribution
	} else {
		env.DeviceID = attribution
	}
	for _, item := range batch {
		env.Events = append(env.Events, item.payload)
	}
	if s.sendEnvelope(env) {
		s.sent.Add(1)
		s.events.Add(int64(len(batch)))
		s.consumePendingDropped(attribution, dropped)
		return
	}
	s.failed.Add(1)
	s.dropped.Add(int64(len(batch)))
	s.addPendingDropped(attribution, len(batch))
}

func (s *deviceEventSink) sendEnvelope(env sinkEnvelope) bool {
	data, err := json.Marshal(env)
	if err != nil {
		return false
	}
	ctx, cancel := context.WithTimeout(context.Background(), eventSinkDialTimeout)
	defer cancel()
	conn, err := s.dial(ctx, "unix", s.socketPath)
	if err != nil {
		return false
	}
	defer conn.Close()
	_ = conn.SetWriteDeadline(s.now().Add(eventSinkWriteTimeout))
	if _, err := conn.Write(data); err != nil {
		return false
	}
	return true
}

func (s *deviceEventSink) addPendingDropped(attribution string, count int) {
	if count <= 0 {
		return
	}
	s.dropMu.Lock()
	defer s.dropMu.Unlock()
	if _, exists := s.pendingDropped[attribution]; !exists && len(s.pendingDropped) >= 64 {
		return
	}
	s.pendingDropped[attribution] += count
}

func (s *deviceEventSink) peekPendingDropped(attribution string) int {
	s.dropMu.Lock()
	defer s.dropMu.Unlock()
	dropped := s.pendingDropped[attribution]
	if dropped > 100000 {
		return 100000
	}
	return dropped
}

func (s *deviceEventSink) consumePendingDropped(attribution string, count int) {
	if count <= 0 {
		return
	}
	s.dropMu.Lock()
	defer s.dropMu.Unlock()
	current := s.pendingDropped[attribution]
	if current <= count {
		delete(s.pendingDropped, attribution)
		return
	}
	s.pendingDropped[attribution] = current - count
}

func envDefault(name, fallback string) string {
	if value := strings.TrimSpace(os.Getenv(name)); value != "" {
		return value
	}
	return fallback
}
