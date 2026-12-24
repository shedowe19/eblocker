package main

import (
	"context"
	"errors"
	"io"
	"net"
	"net/http"
	"testing"

	"github.com/quic-go/quic-go"
)

func TestEquivalentTunnelResponse(t *testing.T) {
	headers := http.Header{
		"Sec-Websocket-Protocol": {"chat"},
		"X-Upstream-Handshake":   {"accepted"},
	}
	equivalent := &HTTPResponseMessage{
		StatusCode: http.StatusOK,
		Header: http.Header{
			"Sec-Websocket-Protocol": {"chat"},
			"X-Upstream-Handshake":   {"accepted"},
			"Content-Length":         {"0"},
		},
	}
	if !equivalentTunnelResponse(http.StatusOK, headers, nil, equivalent) {
		t.Fatal("identical response with normalized Content-Length: 0 must count as unchanged")
	}

	cases := []struct {
		name string
		resp *HTTPResponseMessage
	}{
		{
			name: "nil response",
		},
		{
			name: "status changed",
			resp: &HTTPResponseMessage{StatusCode: http.StatusForbidden, Header: headers.Clone()},
		},
		{
			name: "header added",
			resp: &HTTPResponseMessage{
				StatusCode: http.StatusOK,
				Header: http.Header{
					"Sec-Websocket-Protocol": {"chat"},
					"X-Upstream-Handshake":   {"accepted"},
					"X-Policy":               {"blocked"},
					"Content-Length":         {"0"},
				},
			},
		},
		{
			name: "header removed",
			resp: &HTTPResponseMessage{
				StatusCode: http.StatusOK,
				Header: http.Header{
					"Sec-Websocket-Protocol": {"chat"},
					"Content-Length":         {"0"},
				},
			},
		},
		{
			name: "header value changed",
			resp: &HTTPResponseMessage{
				StatusCode: http.StatusOK,
				Header: http.Header{
					"Sec-Websocket-Protocol": {"other"},
					"X-Upstream-Handshake":   {"accepted"},
					"Content-Length":         {"0"},
				},
			},
		},
		{
			name: "body added",
			resp: &HTTPResponseMessage{
				StatusCode: http.StatusOK,
				Header:     headers.Clone(),
				Body:       []byte("blocked"),
			},
		},
	}
	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			if equivalentTunnelResponse(http.StatusOK, headers, nil, tc.resp) {
				t.Fatal("modified/invalid ICAP response must not be treated as unchanged")
			}
		})
	}
}

func TestIsBenignTunnelClose(t *testing.T) {
	benign := []error{
		nil,
		io.EOF,
		net.ErrClosed,
		io.ErrClosedPipe,
		context.Canceled,
		context.DeadlineExceeded,
		&quic.StreamError{ErrorCode: 0},
		&quic.ApplicationError{ErrorCode: 0},
	}
	for _, err := range benign {
		if !isBenignTunnelClose(err) {
			t.Errorf("isBenignTunnelClose(%T %v) = false, want true", err, err)
		}
	}
	if isBenignTunnelClose(errors.New("upstream TLS failure")) {
		t.Fatal("unexpected tunnel failure must not be classified as benign close")
	}
}
