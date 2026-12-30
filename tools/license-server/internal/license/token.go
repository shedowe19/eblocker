package license

import (
	"crypto/ed25519"
	"encoding/base64"
	"encoding/json"
	"errors"
	"fmt"
	"strings"
)

// TokenPrefix is the prefix and version identifier of activation tokens.
const TokenPrefix = "eb1"

var (
	// ErrTokenFormat indicates that a token does not have a valid structure.
	ErrTokenFormat = errors.New("license: invalid token format")
	// ErrTokenSignature indicates that a token signature is invalid.
	ErrTokenSignature = errors.New("license: invalid token signature")
	// ErrTokenVersion indicates that a token has an unsupported version.
	ErrTokenVersion = errors.New("license: unsupported token version")
)

// TokenClaims are the payload claims of a signed activation token.
type TokenClaims struct {
	V        int    `json:"v"`
	Kid      string `json:"kid"`
	DeviceID string `json:"deviceId"`
	Iat      int64  `json:"iat"`
	Jti      string `json:"jti"`
}

// SignToken serializes claims and signs them with priv, returning a token of
// the form eb1.<base64url(payload)>.<base64url(signature)>.
func SignToken(priv ed25519.PrivateKey, claims TokenClaims) (string, error) {
	if len(priv) != ed25519.PrivateKeySize {
		return "", errors.New("license: invalid private key length")
	}
	payload, err := json.Marshal(claims)
	if err != nil {
		return "", fmt.Errorf("license: marshal token claims: %w", err)
	}
	signingInput := TokenPrefix + "." + base64.RawURLEncoding.EncodeToString(payload)
	signature := ed25519.Sign(priv, []byte(signingInput))
	return signingInput + "." + base64.RawURLEncoding.EncodeToString(signature), nil
}

// VerifyToken verifies the signature and version of token using pub and
// returns its claims.
func VerifyToken(pub ed25519.PublicKey, token string) (TokenClaims, error) {
	var claims TokenClaims

	parts := strings.Split(token, ".")
	if len(parts) != 3 || parts[0] != TokenPrefix || parts[1] == "" || parts[2] == "" {
		return claims, ErrTokenFormat
	}
	payload, err := base64.RawURLEncoding.DecodeString(parts[1])
	if err != nil {
		return claims, ErrTokenFormat
	}
	signature, err := base64.RawURLEncoding.DecodeString(parts[2])
	if err != nil {
		return claims, ErrTokenFormat
	}
	if err := json.Unmarshal(payload, &claims); err != nil {
		return claims, ErrTokenFormat
	}
	if claims.V != 1 {
		return claims, ErrTokenVersion
	}
	if len(pub) != ed25519.PublicKeySize {
		return claims, ErrTokenSignature
	}
	if len(signature) != ed25519.SignatureSize {
		return claims, ErrTokenSignature
	}
	signingInput := parts[0] + "." + parts[1]
	if !ed25519.Verify(pub, []byte(signingInput), signature) {
		return claims, ErrTokenSignature
	}
	return claims, nil
}
