package org.eblocker.server.common.recorder;

/**
 * Stages of the bounded device event layer (schema v1).
 */
public enum DeviceEventStage {
    DNS_QUERY,
    DNS_CNAME,
    DNS_ANSWER,
    FILTER_DECISION,
    CONNECT_TCP,
    TLS_HANDSHAKE,
    QUIC,
    ABORT,
    TOR,
    PLAYBACK_MARKER,
    EXCEPTION,
    SYSTEM
}
