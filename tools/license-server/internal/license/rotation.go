package license

import (
	"crypto/hmac"
	"crypto/sha256"
	"crypto/subtle"
	"encoding/binary"
	"strings"
	"time"
)

const (
	// CodeLength is the number of characters in a rotating developer code.
	CodeLength = 8
	// CodeAlphabet contains the unambiguous uppercase characters used for
	// rotating developer codes.
	CodeAlphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
)

// StepAt returns the time-step index containing t for a rotation period of
// seconds.
func StepAt(t time.Time, seconds int) int64 {
	if seconds <= 0 {
		seconds = 1
	}
	sec := int64(seconds)
	unix := t.Unix()
	if unix >= 0 {
		return unix / sec
	}
	// Floor division for times before the Unix epoch.
	return -((-unix + sec - 1) / sec)
}

// CodeForStep derives the rotating developer code for step from secret.
func CodeForStep(secret []byte, step int64) string {
	mac := hmac.New(sha256.New, secret)
	var stepBytes [8]byte
	binary.BigEndian.PutUint64(stepBytes[:], uint64(step))
	mac.Write(stepBytes[:])
	sum := mac.Sum(nil)

	code := make([]byte, CodeLength)
	for i := 0; i < CodeLength; i++ {
		code[i] = CodeAlphabet[sum[i]%32]
	}
	return string(code)
}

// ValidateCode reports whether code matches the current or previous rotation
// step at now. Surrounding whitespace is ignored and comparison is done in
// constant time.
func ValidateCode(secret []byte, code string, now time.Time, seconds int) bool {
	code = strings.TrimSpace(code)
	if len(code) != CodeLength {
		return false
	}
	step := StepAt(now, seconds)
	current := CodeForStep(secret, step)
	previous := CodeForStep(secret, step-1)
	currentMatch := subtle.ConstantTimeCompare([]byte(code), []byte(current))
	previousMatch := subtle.ConstantTimeCompare([]byte(code), []byte(previous))
	return (currentMatch | previousMatch) == 1
}
