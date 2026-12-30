package license

import (
	"crypto/ed25519"
	"crypto/rand"
	"encoding/base64"
	"encoding/json"
	"errors"
	"strings"
	"testing"
)

func newTestKeyPair(t *testing.T) (ed25519.PublicKey, ed25519.PrivateKey) {
	t.Helper()
	pub, priv, err := ed25519.GenerateKey(rand.Reader)
	if err != nil {
		t.Fatalf("ed25519.GenerateKey: %v", err)
	}
	return pub, priv
}

func testClaims() TokenClaims {
	return TokenClaims{
		V:        1,
		Kid:      "1",
		DeviceID: "3f8a9c1e-5b2d-4e7f-9a10-8c6d7e5f4a3b",
		Iat:      1798632000,
		Jti:      "0123456789abcdef0123456789abcdef",
	}
}

func TestSignVerifyRoundtrip(t *testing.T) {
	pub, priv := newTestKeyPair(t)
	claims := testClaims()

	token, err := SignToken(priv, claims)
	if err != nil {
		t.Fatalf("SignToken: %v", err)
	}
	if TokenPrefix != "eb1" {
		t.Fatalf("TokenPrefix = %q, want %q", TokenPrefix, "eb1")
	}
	if !strings.HasPrefix(token, TokenPrefix+".") {
		t.Fatalf("token %q does not start with %q", token, TokenPrefix+".")
	}
	parts := strings.Split(token, ".")
	if len(parts) != 3 {
		t.Fatalf("token has %d dot parts, want 3: %q", len(parts), token)
	}
	if parts[0] != TokenPrefix {
		t.Fatalf("token prefix part = %q, want %q", parts[0], TokenPrefix)
	}
	for i, part := range parts[1:] {
		if part == "" {
			t.Fatalf("token part %d is empty", i+1)
		}
		if strings.Contains(part, "=") {
			t.Fatalf("token part %d is base64 padded: %q", i+1, part)
		}
		if _, err := base64.RawURLEncoding.DecodeString(part); err != nil {
			t.Fatalf("token part %d is not raw base64url: %v", i+1, err)
		}
	}

	// Payload JSON field names must match the wire format.
	payload, err := base64.RawURLEncoding.DecodeString(parts[1])
	if err != nil {
		t.Fatalf("decode payload: %v", err)
	}
	var raw map[string]any
	if err := json.Unmarshal(payload, &raw); err != nil {
		t.Fatalf("payload is not JSON: %v", err)
	}
	for _, field := range []string{"v", "kid", "deviceId", "iat", "jti"} {
		if _, ok := raw[field]; !ok {
			t.Fatalf("payload JSON missing field %q: %s", field, payload)
		}
	}

	got, err := VerifyToken(pub, token)
	if err != nil {
		t.Fatalf("VerifyToken: %v", err)
	}
	if got != claims {
		t.Fatalf("verified claims = %+v, want %+v", got, claims)
	}
}

func TestVerifyRejectsTamperedPayloadSignatureWrongKey(t *testing.T) {
	pub, priv := newTestKeyPair(t)
	otherPub, _ := newTestKeyPair(t)
	claims := testClaims()

	token, err := SignToken(priv, claims)
	if err != nil {
		t.Fatalf("SignToken: %v", err)
	}
	parts := strings.Split(token, ".")

	t.Run("tampered payload", func(t *testing.T) {
		payload, err := base64.RawURLEncoding.DecodeString(parts[1])
		if err != nil {
			t.Fatalf("decode payload: %v", err)
		}
		var tampered TokenClaims
		if err := json.Unmarshal(payload, &tampered); err != nil {
			t.Fatalf("unmarshal payload: %v", err)
		}
		tampered.DeviceID = "00000000-0000-0000-0000-000000000000"
		newPayload, err := json.Marshal(tampered)
		if err != nil {
			t.Fatalf("marshal tampered payload: %v", err)
		}
		fake := TokenPrefix + "." + base64.RawURLEncoding.EncodeToString(newPayload) + "." + parts[2]
		if _, err := VerifyToken(pub, fake); !errors.Is(err, ErrTokenSignature) {
			t.Fatalf("VerifyToken(tampered payload) error = %v, want ErrTokenSignature", err)
		}
	})

	t.Run("tampered signature", func(t *testing.T) {
		sig, err := base64.RawURLEncoding.DecodeString(parts[2])
		if err != nil {
			t.Fatalf("decode signature: %v", err)
		}
		sig[0] ^= 0x01
		fake := parts[0] + "." + parts[1] + "." + base64.RawURLEncoding.EncodeToString(sig)
		if _, err := VerifyToken(pub, fake); !errors.Is(err, ErrTokenSignature) {
			t.Fatalf("VerifyToken(tampered signature) error = %v, want ErrTokenSignature", err)
		}
	})

	t.Run("wrong key", func(t *testing.T) {
		if _, err := VerifyToken(otherPub, token); !errors.Is(err, ErrTokenSignature) {
			t.Fatalf("VerifyToken(wrong key) error = %v, want ErrTokenSignature", err)
		}
	})
}

func TestVerifyRejectsBadFormatAndVersion(t *testing.T) {
	pub, priv := newTestKeyPair(t)
	valid, err := SignToken(priv, testClaims())
	if err != nil {
		t.Fatalf("SignToken: %v", err)
	}
	validParts := strings.Split(valid, ".")

	validSig := validParts[2]

	version2Token, err := SignToken(priv, TokenClaims{
		V:        2,
		Kid:      "1",
		DeviceID: "3f8a9c1e-5b2d-4e7f-9a10-8c6d7e5f4a3b",
		Iat:      1798632000,
		Jti:      "0123456789abcdef0123456789abcdef",
	})
	if err != nil {
		t.Fatalf("SignToken(v2): %v", err)
	}

	formatCases := []struct {
		name  string
		token string
	}{
		{"empty", ""},
		{"no dots", "not-a-token"},
		{"wrong prefix", "eb2." + validParts[1] + "." + validSig},
		{"missing signature", TokenPrefix + "." + validParts[1]},
		{"extra part", valid + ".extra"},
		{"empty payload", TokenPrefix + ".." + validSig},
		{"empty signature", TokenPrefix + "." + validParts[1] + "."},
		{"invalid payload base64", TokenPrefix + ".!!!." + validSig},
		{"invalid signature base64", TokenPrefix + "." + validParts[1] + ".!!!"},
		{"payload not json", TokenPrefix + "." + base64.RawURLEncoding.EncodeToString([]byte("not json")) + "." + validSig},
		{"padded payload", TokenPrefix + "." + validParts[1] + "=." + validSig},
		{"padded signature", TokenPrefix + "." + validParts[1] + "." + validSig + "="},
	}
	for _, tc := range formatCases {
		t.Run(tc.name, func(t *testing.T) {
			if _, err := VerifyToken(pub, tc.token); !errors.Is(err, ErrTokenFormat) {
				t.Fatalf("VerifyToken(%q) error = %v, want ErrTokenFormat", tc.token, err)
			}
		})
	}

	t.Run("unsupported version", func(t *testing.T) {
		if _, err := VerifyToken(pub, version2Token); !errors.Is(err, ErrTokenVersion) {
			t.Fatalf("VerifyToken(v2) error = %v, want ErrTokenVersion", err)
		}
	})

	t.Run("forged version with bad signature is rejected as signature error before version", func(t *testing.T) {
		v2Parts := strings.Split(version2Token, ".")
		v2Payload, err := base64.RawURLEncoding.DecodeString(v2Parts[1])
		if err != nil {
			t.Fatalf("decode v2 payload: %v", err)
		}
		var forged TokenClaims
		if err := json.Unmarshal(v2Payload, &forged); err != nil {
			t.Fatalf("unmarshal v2 payload: %v", err)
		}
		forged.Kid = "forged"
		newPayload, err := json.Marshal(forged)
		if err != nil {
			t.Fatalf("marshal forged payload: %v", err)
		}
		forgedToken := TokenPrefix + "." + base64.RawURLEncoding.EncodeToString(newPayload) + "." + v2Parts[2]
		if _, err := VerifyToken(pub, forgedToken); !errors.Is(err, ErrTokenSignature) {
			t.Fatalf("VerifyToken(forged v2) error = %v, want ErrTokenSignature", err)
		}
	})

	t.Run("wrong key with unsupported version is rejected as signature error", func(t *testing.T) {
		otherPub, _ := newTestKeyPair(t)
		if _, err := VerifyToken(otherPub, version2Token); !errors.Is(err, ErrTokenSignature) {
			t.Fatalf("VerifyToken(v2 wrong key) error = %v, want ErrTokenSignature", err)
		}
	})

	t.Run("invalid public key length", func(t *testing.T) {
		if _, err := VerifyToken(ed25519.PublicKey([]byte("short")), valid); err == nil {
			t.Fatal("VerifyToken with invalid public key length succeeded, want error")
		}
	})
}
