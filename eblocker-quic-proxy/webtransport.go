package main

import (
	"context"
	"crypto/tls"
	"errors"
	"io"
	"net"
	"net/http"
	"sync"
	"time"

	"github.com/dunglas/httpsfv"
	"github.com/quic-go/quic-go"
	"github.com/quic-go/quic-go/http3"
	"github.com/quic-go/webtransport-go"
)

func parseWebTransportProtocols(header http.Header) []string {
	values := header.Values("WT-Available-Protocols")
	if len(values) == 0 {
		return nil
	}
	list, err := httpsfv.UnmarshalList(values)
	if err != nil {
		return nil
	}
	protocols := make([]string, 0, len(list))
	for _, item := range list {
		item, ok := item.(httpsfv.Item)
		if !ok {
			return nil
		}
		value, ok := item.Value.(string)
		if !ok {
			return nil
		}
		protocols = append(protocols, value)
	}
	return protocols
}

func (p *Proxy) serveWebTransportTunnel(w http.ResponseWriter, r *http.Request, reqMsg *HTTPRequestMessage, clientIP string) {
	host := reqMsg.Host
	timeout := p.cfg.UpstreamHeaderTimeout
	if timeout <= 0 {
		timeout = 30 * time.Second
	}
	ctx, cancel := context.WithTimeout(r.Context(), timeout)

	tlsCfg := p.upstream.TLSClientConfig.Clone()
	tlsCfg.MinVersion = tls.VersionTLS13
	tlsCfg.ServerName = host
	tlsCfg.NextProtos = []string{http3.NextProtoH3}
	quicCfg := &quic.Config{
		HandshakeIdleTimeout:             timeout,
		MaxIdleTimeout:                   60 * time.Second,
		KeepAlivePeriod:                  15 * time.Second,
		Allow0RTT:                        false,
		EnableDatagrams:                  true,
		EnableStreamResetPartialDelivery: true,
		MaxIncomingStreams:               p.cfg.MaxTunnelStreams + 16,
		MaxIncomingUniStreams:            p.cfg.MaxTunnelStreams + 16,
	}
	addr := net.JoinHostPort(host, "443")
	qconn, err := p.quicDial(ctx, addr, tlsCfg, quicCfg)
	if err != nil {
		cancel()
		p.logf("webtransport upstream QUIC handshake failed for CONNECT %s", host)
		writeHTTPError(w, http.StatusBadGateway, "Bad Gateway")
		return
	}
	wtTr := &webtransport.Transport{
		Config: &webtransport.Config{
			MaxIncomingStreams:    p.cfg.MaxTunnelStreams,
			MaxIncomingUniStreams: p.cfg.MaxTunnelStreams,
			MaxIncomingData:       16 << 20,
		},
		TLSClientConfig:      tlsCfg,
		QUICConfig:           quicCfg,
		ApplicationProtocols: parseWebTransportProtocols(reqMsg.Header),
	}
	clientConn, err := wtTr.NewClientConn(qconn)
	if err != nil {
		cancel()
		_ = wtTr.Close()
		_ = qconn.CloseWithError(quic.ApplicationErrorCode(http3.ErrCodeNoError), "")
		p.logf("webtransport upstream HTTP/3 setup failed for CONNECT %s", host)
		writeHTTPError(w, http.StatusBadGateway, "Bad Gateway")
		return
	}
	rsp, upstreamSess, dialErr := clientConn.Dial(ctx, reqMsg.URL.String(), reqMsg.Header)
	cancel()
	if dialErr != nil {
		_ = wtTr.Close()
		if rsp != nil {
			status := rsp.StatusCode
			headers := tunnelHeaderCopy(rsp.Header)
			if status >= 200 && status < 600 {
				if err := validateResponseHeaders(headers); err == nil {
					prepared, proceed, filterErr := p.filterTunnelHandshakeResponse(r.Context(), reqMsg, status, responseReason(rsp), headers, nil, clientIP)
					if filterErr != nil {
						_ = qconn.CloseWithError(quic.ApplicationErrorCode(http3.ErrCodeNoError), "")
						p.logf("ICAP RESPMOD failed for webtransport rejection %s", host)
						writeHTTPError(w, http.StatusBadGateway, "Bad Gateway")
						return
					}
					if !proceed {
						_ = qconn.CloseWithError(quic.ApplicationErrorCode(http3.ErrCodeNoError), "")
						if prepared != nil {
							p.writePreparedOrAbort(w, http.MethodConnect, host, prepared)
						}
						return
					}
					preparedResp, prepErr := prepareHTTPResponse(http.MethodConnect, &HTTPResponseMessage{
						StatusCode: status,
						Reason:     responseReason(rsp),
						Header:     headers,
					})
					if prepErr == nil {
						_ = qconn.CloseWithError(quic.ApplicationErrorCode(http3.ErrCodeNoError), "")
						p.writePreparedOrAbort(w, http.MethodConnect, host, preparedResp)
						return
					}
				}
			}
		}
		_ = qconn.CloseWithError(quic.ApplicationErrorCode(http3.ErrCodeNoError), "")
		p.logf("webtransport upstream session setup failed for CONNECT %s", host)
		writeHTTPError(w, http.StatusBadGateway, "Bad Gateway")
		return
	}
	if rsp == nil || rsp.StatusCode < 200 || rsp.StatusCode >= 300 {
		_ = wtTr.Close()
		if upstreamSess != nil {
			_ = upstreamSess.CloseWithError(0, "")
		}
		_ = qconn.CloseWithError(quic.ApplicationErrorCode(http3.ErrCodeNoError), "")
		p.logf("webtransport upstream returned non-2xx handshake for CONNECT %s", host)
		writeHTTPError(w, http.StatusBadGateway, "Bad Gateway")
		return
	}
	context.AfterFunc(upstreamSess.Context(), func() {
		_ = qconn.CloseWithError(quic.ApplicationErrorCode(http3.ErrCodeNoError), "")
	})
	closeUpstream := func() {
		_ = upstreamSess.CloseWithError(0, "")
		_ = qconn.CloseWithError(quic.ApplicationErrorCode(http3.ErrCodeNoError), "")
		_ = wtTr.Close()
	}

	responseHeaders := tunnelHeaderCopy(rsp.Header)
	if err := validateResponseHeaders(responseHeaders); err != nil {
		closeUpstream()
		p.logf("webtransport upstream returned invalid handshake headers for CONNECT %s", host)
		writeHTTPError(w, http.StatusBadGateway, "Bad Gateway")
		return
	}
	prepared, proceed, err := p.filterTunnelHandshakeResponse(r.Context(), reqMsg, http.StatusOK, http.StatusText(http.StatusOK), responseHeaders, nil, clientIP)
	if err != nil {
		closeUpstream()
		p.logf("ICAP RESPMOD failed for webtransport handshake %s", host)
		writeHTTPError(w, http.StatusBadGateway, "Bad Gateway")
		return
	}
	if !proceed {
		closeUpstream()
		if prepared != nil {
			p.writePreparedOrAbort(w, http.MethodConnect, host, prepared)
		}
		return
	}

	applyTunnelHeaders(w, responseHeaders)
	clientSess, err := p.wtServer.Upgrade(w, r)
	if err != nil {
		closeUpstream()
		p.logf("webtransport client session upgrade failed for CONNECT %s", host)
		writeHTTPError(w, http.StatusBadGateway, "Bad Gateway")
		return
	}
	p.bridgeWebTransport(clientSess, upstreamSess, host)
	closeUpstream()
}

type wtRelayWG struct {
	wg sync.WaitGroup
}

func (g *wtRelayWG) add(fn func()) {
	g.wg.Add(1)
	go func() {
		defer g.wg.Done()
		fn()
	}()
}

func (p *Proxy) bridgeWebTransport(clientSess, upstreamSess *webtransport.Session, host string) {
	var idle *idleTracker
	closeBoth := func() {
		_ = clientSess.CloseWithError(0, "tunnel closed")
		_ = upstreamSess.CloseWithError(0, "tunnel closed")
	}
	idle = newIdleTracker(p.cfg.TunnelIdleTimeout, func() {
		p.logf("webtransport tunnel idle timeout for CONNECT %s", host)
		closeBoth()
	})
	defer idle.stop()
	stopClient := context.AfterFunc(clientSess.Context(), func() {
		_ = upstreamSess.CloseWithError(0, "")
	})
	defer stopClient()
	stopUpstream := context.AfterFunc(upstreamSess.Context(), func() {
		_ = clientSess.CloseWithError(0, "")
	})
	defer stopUpstream()

	limiter := &streamLimiter{max: p.cfg.MaxTunnelStreams}
	var loops wtRelayWG
	var relays sync.WaitGroup
	ctx := context.Background()

	loops.add(func() {
		p.acceptWTSessionStreams(ctx, clientSess, upstreamSess, limiter, idle, &relays, host)
	})
	loops.add(func() {
		p.acceptWTSessionStreams(ctx, upstreamSess, clientSess, limiter, idle, &relays, host)
	})
	loops.add(func() {
		p.relayWTDatagrams(clientSess, upstreamSess, idle, host)
	})
	loops.add(func() {
		p.relayWTDatagrams(upstreamSess, clientSess, idle, host)
	})
	loops.wg.Wait()
	closeBoth()
	relays.Wait()
	p.logf("webtransport tunnel closed for CONNECT %s", host)
}

func (p *Proxy) acceptWTSessionStreams(ctx context.Context, local, remote *webtransport.Session, limiter *streamLimiter, idle *idleTracker, relays *sync.WaitGroup, host string) {
	var bidiWG, uniWG wtRelayWG
	bidiWG.add(func() {
		for {
			stream, err := local.AcceptStream(local.Context())
			if err != nil {
				return
			}
			idle.touch()
			if !limiter.acquire() {
				p.rejectLog.logReject("webtransport_stream_limit", "WebTransport stream limit reached for CONNECT "+host)
				stream.CancelRead(0)
				stream.CancelWrite(0)
				continue
			}
			relays.Add(1)
			go func(src *webtransport.Stream) {
				defer relays.Done()
				defer limiter.release()
				dst, err := remote.OpenStreamSync(remote.Context())
				if err != nil {
					src.CancelRead(0)
					src.CancelWrite(0)
					return
				}
				relayWTBidi(src, dst, idle)
			}(stream)
		}
	})
	uniWG.add(func() {
		for {
			stream, err := local.AcceptUniStream(local.Context())
			if err != nil {
				return
			}
			idle.touch()
			if !limiter.acquire() {
				p.rejectLog.logReject("webtransport_stream_limit", "WebTransport stream limit reached for CONNECT "+host)
				stream.CancelRead(0)
				continue
			}
			relays.Add(1)
			go func(src *webtransport.ReceiveStream) {
				defer relays.Done()
				defer limiter.release()
				dst, err := remote.OpenUniStreamSync(remote.Context())
				if err != nil {
					src.CancelRead(0)
					return
				}
				relayWTUni(src, dst, idle)
			}(stream)
		}
	})
	bidiWG.wg.Wait()
	uniWG.wg.Wait()
}

func relayWTBidi(a, b *webtransport.Stream, idle *idleTracker) {
	copyDir := func(dst io.Writer, src io.Reader, dstStream *webtransport.Stream, srcStream *webtransport.Stream) error {
		buf := make([]byte, 32*1024)
		_, err := io.CopyBuffer(
			activityWriter{w: dst, touch: resetIdleOnActivity(idle)},
			activityReader{r: src, touch: resetIdleOnActivity(idle)},
			buf,
		)
		if err == nil {
			_ = dstStream.Close()
			return nil
		}
		dstStream.CancelWrite(0)
		srcStream.CancelRead(0)
		return err
	}
	errCh := make(chan error, 2)
	go func() { errCh <- copyDir(b, a, b, a) }()
	go func() { errCh <- copyDir(a, b, a, b) }()
	first := <-errCh
	if first != nil {
		a.CancelRead(0)
		a.CancelWrite(0)
		b.CancelRead(0)
		b.CancelWrite(0)
	}
	<-errCh
}

func relayWTUni(src *webtransport.ReceiveStream, dst *webtransport.SendStream, idle *idleTracker) {
	buf := make([]byte, 32*1024)
	_, err := io.CopyBuffer(
		activityWriter{w: dst, touch: resetIdleOnActivity(idle)},
		activityReader{r: src, touch: resetIdleOnActivity(idle)},
		buf,
	)
	if err != nil {
		dst.CancelWrite(0)
		src.CancelRead(0)
		return
	}
	_ = dst.Close()
}

func (p *Proxy) relayWTDatagrams(src, dst *webtransport.Session, idle *idleTracker, host string) {
	for {
		data, err := src.ReceiveDatagram(src.Context())
		if err != nil {
			return
		}
		idle.touch()
		if len(data) > p.cfg.MaxTunnelDatagramSize {
			p.rejectLog.logReject("webtransport_datagram_size", "WebTransport datagram exceeds limit for CONNECT "+host)
			continue
		}
		if err := dst.SendDatagram(data); err != nil {
			if errors.Is(err, context.Canceled) || src.Context().Err() != nil || dst.Context().Err() != nil {
				return
			}
			p.rejectLog.logReject("webtransport_datagram_send", "WebTransport datagram could not be forwarded for CONNECT "+host)
		} else {
			idle.touch()
		}
	}
}
