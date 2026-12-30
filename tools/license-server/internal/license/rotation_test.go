package license

import (
	"strings"
	"testing"
	"time"
)

func TestCodeForStepDeterministic(t *testing.T) {
	secret := []byte("test-rotation-secret-0123456789")
	step := int64(987654321)

	first := CodeForStep(secret, step)
	second := CodeForStep(secret, step)
	if first != second {
		t.Fatalf("CodeForStep not deterministic: %q != %q", first, second)
	}

	if CodeLength != 8 {
		t.Fatalf("CodeLength = %d, want 8", CodeLength)
	}
	if CodeAlphabet != "ABCDEFGHJKLMNPQRSTUVWXYZ23456789" {
		t.Fatalf("CodeAlphabet = %q, want %q", CodeAlphabet, "ABCDEFGHJKLMNPQRSTUVWXYZ23456789")
	}
	if len(CodeAlphabet) != 32 {
		t.Fatalf("len(CodeAlphabet) = %d, want 32", len(CodeAlphabet))
	}
	if len(first) != CodeLength {
		t.Fatalf("len(CodeForStep) = %d, want %d", len(first), CodeLength)
	}
	for i := 0; i < len(first); i++ {
		if !strings.ContainsRune(CodeAlphabet, rune(first[i])) {
			t.Fatalf("code %q contains character %q outside CodeAlphabet", first, first[i])
		}
	}

	// Different secrets must yield different codes for the same step.
	other := CodeForStep([]byte("another-rotation-secret-9876543210"), step)
	if other == first {
		t.Fatalf("codes for different secrets are equal: %q", first)
	}
}

func TestStepAt(t *testing.T) {
	const seconds = 60
	base := time.Unix(1798632000, 0).UTC() // 2026-12-30T12:00:00Z, divisible by 60

	cases := []struct {
		name string
		t    time.Time
		want int64
	}{
		{"start of step", base, 29977200},
		{"last second of step", base.Add(59*time.Second + 999*time.Millisecond), 29977200},
		{"next step", base.Add(60 * time.Second), 29977201},
		{"previous second", base.Add(-time.Second), 29977199},
	}
	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			if got := StepAt(tc.t, seconds); got != tc.want {
				t.Fatalf("StepAt(%v, %d) = %d, want %d", tc.t, seconds, got, tc.want)
			}
		})
	}
}

func TestValidateCodeAcceptsCurrentAndPrevious(t *testing.T) {
	secret := []byte("test-rotation-secret-0123456789")
	const seconds = 60
	now := time.Date(2026, 12, 30, 12, 0, 15, 0, time.UTC)
	step := StepAt(now, seconds)

	current := CodeForStep(secret, step)
	previous := CodeForStep(secret, step-1)
	twoStepsOld := CodeForStep(secret, step-2)

	cases := []struct {
		name string
		code string
		want bool
	}{
		{"current", current, true},
		{"previous", previous, true},
		{"current surrounded by whitespace", "  " + current + "\t\n", true},
		{"two steps old", twoStepsOld, false},
		{"empty", "", false},
		{"short", current[:CodeLength-1], false},
		{"lowercase", strings.ToLower(current), false},
	}
	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			if got := ValidateCode(secret, tc.code, now, seconds); got != tc.want {
				t.Fatalf("ValidateCode(%q) = %v, want %v", tc.code, got, tc.want)
			}
		})
	}
}

func TestValidateCodeStepBoundary(t *testing.T) {
	secret := []byte("test-rotation-secret-0123456789")
	const seconds = 60
	now := time.Date(2026, 12, 30, 12, 0, 0, 0, time.UTC)
	step := StepAt(now, seconds)

	current := CodeForStep(secret, step)
	previous := CodeForStep(secret, step-1)

	// One second before the step boundary, the current code is still in the future.
	if ValidateCode(secret, current, now.Add(-time.Second), seconds) {
		t.Fatal("next-step code must not be accepted early")
	}
	if !ValidateCode(secret, previous, now.Add(-time.Second), seconds) {
		t.Fatal("previous code should be accepted during its own step")
	}
	// During the current step both current and previous are accepted.
	if !ValidateCode(secret, current, now.Add(59*time.Second), seconds) {
		t.Fatal("current code should be accepted at the end of its step")
	}
	if !ValidateCode(secret, previous, now.Add(59*time.Second), seconds) {
		t.Fatal("previous code should be accepted during the current step")
	}
	// One step later the old code is two steps old and must be rejected.
	if ValidateCode(secret, previous, now.Add(60*time.Second), seconds) {
		t.Fatal("previous code must expire after the next step starts")
	}
	if !ValidateCode(secret, current, now.Add(60*time.Second), seconds) {
		t.Fatal("current code should still be accepted as previous after rotation")
	}
}

func TestRotationChangesEveryStep(t *testing.T) {
	secret := []byte("test-rotation-secret-0123456789")
	step := int64(4242)
	a := CodeForStep(secret, step)
	b := CodeForStep(secret, step+1)
	if a == b {
		t.Fatalf("codes for steps %d and %d are equal: %q", step, step+1, a)
	}

	// Distinctness across a range of consecutive steps (collision probability is negligible).
	prev := a
	for s := step + 1; s < step+200; s++ {
		cur := CodeForStep(secret, s)
		if cur == prev {
			t.Fatalf("codes for steps %d and %d are equal: %q", s-1, s, cur)
		}
		prev = cur
	}
}
