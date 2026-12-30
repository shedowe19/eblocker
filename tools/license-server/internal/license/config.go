package license

import (
	"encoding/json"
	"errors"
	"fmt"
	"os"
	"path/filepath"
)

// StandardLicense describes the local FAMLFT standard license stored in the
// license service configuration.
type StandardLicense struct {
	ProductID   string   `json:"productId"`
	ProductName string   `json:"productName"`
	Features    []string `json:"features"`
}

// Config is the persistent license service configuration.
type Config struct {
	AdminPasswordHash string          `json:"adminPasswordHash"`
	RotationSecret    string          `json:"rotationSecret"`
	StandardLicense   StandardLicense `json:"standardLicense"`
	RotationSeconds   int             `json:"rotationSeconds"`
}

// DefaultConfig returns a configuration with the standard license defaults.
func DefaultConfig() *Config {
	return &Config{
		StandardLicense: StandardLicense{
			ProductID:   "FAMLFT",
			ProductName: "eBlocker Family Lifetime (Cube)",
			Features:    []string{"WOL", "BAS", "PRO", "FAM"},
		},
		RotationSeconds: 60,
	}
}

// LoadConfig reads and parses the JSON configuration at path.
func LoadConfig(path string) (*Config, error) {
	data, err := os.ReadFile(path)
	if err != nil {
		return nil, fmt.Errorf("license: read config: %w", err)
	}
	var cfg Config
	if err := json.Unmarshal(data, &cfg); err != nil {
		return nil, fmt.Errorf("license: parse config: %w", err)
	}
	return &cfg, nil
}

// SaveConfig writes the configuration as JSON using an atomic rename and
// 0600 permissions.
func SaveConfig(path string, c *Config) error {
	if c == nil {
		return errors.New("license: nil config")
	}
	data, err := json.MarshalIndent(c, "", "  ")
	if err != nil {
		return fmt.Errorf("license: marshal config: %w", err)
	}
	data = append(data, '\n')

	dir := filepath.Dir(path)
	tmp, err := os.CreateTemp(dir, ".config-*.tmp")
	if err != nil {
		return fmt.Errorf("license: create temp config: %w", err)
	}
	tmpName := tmp.Name()
	removeTemp := true
	defer func() {
		if removeTemp {
			_ = os.Remove(tmpName)
		}
	}()

	if err := tmp.Chmod(0o600); err != nil {
		_ = tmp.Close()
		return fmt.Errorf("license: chmod temp config: %w", err)
	}
	if _, err := tmp.Write(data); err != nil {
		_ = tmp.Close()
		return fmt.Errorf("license: write temp config: %w", err)
	}
	if err := tmp.Sync(); err != nil {
		_ = tmp.Close()
		return fmt.Errorf("license: sync temp config: %w", err)
	}
	if err := tmp.Close(); err != nil {
		return fmt.Errorf("license: close temp config: %w", err)
	}
	if err := os.Rename(tmpName, path); err != nil {
		return fmt.Errorf("license: replace config: %w", err)
	}
	removeTemp = false
	return nil
}
