package main

import (
	"bufio"
	"context"
	"crypto/rand"
	"encoding/base64"
	"errors"
	"flag"
	"fmt"
	"io"
	"log"
	"math/big"
	"net/http"
	"os"
	"os/signal"
	"path/filepath"
	"strings"
	"syscall"
	"time"

	"golang.org/x/crypto/bcrypt"
	"org.eblocker/eblocker-license-server/internal/license"
)

const (
	defaultListenAddr      = ":8080"
	defaultBasePath        = "/license"
	defaultStateDir        = "/var/lib/eblocker-license"
	defaultTrustedProxies  = "10.0.17.138"
	defaultRotationSeconds = 60

	configFileName      = "config.json"
	signingKeyRelPath   = "keys/developer-signing.key"
	publicKeyRelPath    = "developer-signing-public.pem"
	rotationSecretBytes = 32
	generatedPassLength = 24
)

const adminPasswordAlphabet = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789"

func main() {
	os.Exit(runCLI(os.Args[1:], os.Stdin, os.Stdout, os.Stderr))
}

func runCLI(args []string, stdin io.Reader, stdout, stderr io.Writer) int {
	if len(args) > 0 && args[0] == "init" {
		initArgs := args[1:]
		if containsHelp(initArgs) {
			printInitUsage(stdout)
			return 0
		}
		if err := runInit(initArgs, stdin, stdout); err != nil {
			fmt.Fprintf(stderr, "license-server init: %v\n", err)
			return 1
		}
		return 0
	}
	if containsHelp(args) {
		printServerUsage(stdout)
		return 0
	}
	if err := runServer(args, stderr); err != nil {
		fmt.Fprintf(stderr, "license-server: %v\n", err)
		return 1
	}
	return 0
}

func containsHelp(args []string) bool {
	for _, arg := range args {
		switch arg {
		case "-h", "-help", "--help":
			return true
		}
	}
	return false
}

func printServerUsage(w io.Writer) {
	fmt.Fprint(w, `Usage: license-server [flags]

Serve the Developer Mode license API and admin page.

Flags:
  --listen string             listen address (default ":8080")
  --base-path string          URL base path (default "/license")
  --state-dir string          state directory (default "/var/lib/eblocker-license")
  --trusted-proxies string    comma-separated proxy IPs/CIDRs (default "10.0.17.138")

Subcommands:
  init --state-dir DIR [--admin-password-stdin] [--rotation-seconds 60]
                              create config.json, signing key and public key when absent
`)
}

func printInitUsage(w io.Writer) {
	fmt.Fprint(w, `Usage: license-server init --state-dir DIR [--admin-password-stdin] [--rotation-seconds 60]

Create config.json, keys/developer-signing.key and developer-signing-public.pem.
Existing files are never overwritten. Without --admin-password-stdin a random
admin password is generated and printed once to stdout; nothing is printed in
stdin mode. File contents and secrets are never logged.

Flags:
  --state-dir string        state directory (default "/var/lib/eblocker-license")
  --admin-password-stdin    read the admin password from the first stdin line
  --rotation-seconds int    developer key rotation period in seconds (default 60)
`)
}

type serverOptions struct {
	listen         string
	basePath       string
	stateDir       string
	trustedProxies string
}

func parseServerOptions(args []string) (serverOptions, error) {
	opts := serverOptions{
		listen:         defaultListenAddr,
		basePath:       defaultBasePath,
		stateDir:       defaultStateDir,
		trustedProxies: defaultTrustedProxies,
	}
	fs := flag.NewFlagSet("license-server", flag.ContinueOnError)
	fs.SetOutput(io.Discard)
	fs.StringVar(&opts.listen, "listen", opts.listen, "listen address")
	fs.StringVar(&opts.basePath, "base-path", opts.basePath, "URL base path")
	fs.StringVar(&opts.stateDir, "state-dir", opts.stateDir, "state directory")
	fs.StringVar(&opts.trustedProxies, "trusted-proxies", opts.trustedProxies, "comma-separated trusted proxy IPs/CIDRs")
	if err := fs.Parse(args); err != nil {
		return opts, err
	}
	if fs.NArg() != 0 {
		return opts, fmt.Errorf("unexpected argument: %s", fs.Arg(0))
	}
	if strings.TrimSpace(opts.listen) == "" {
		return opts, errors.New("listen address must not be empty")
	}
	if strings.TrimSpace(opts.stateDir) == "" {
		return opts, errors.New("state-dir must not be empty")
	}
	return opts, nil
}

type initOptions struct {
	stateDir           string
	adminPasswordStdin bool
	rotationSeconds    int
}

func parseInitOptions(args []string) (initOptions, error) {
	opts := initOptions{
		stateDir:        defaultStateDir,
		rotationSeconds: defaultRotationSeconds,
	}
	fs := flag.NewFlagSet("init", flag.ContinueOnError)
	fs.SetOutput(io.Discard)
	fs.StringVar(&opts.stateDir, "state-dir", opts.stateDir, "state directory")
	fs.BoolVar(&opts.adminPasswordStdin, "admin-password-stdin", false, "read the admin password from stdin")
	fs.IntVar(&opts.rotationSeconds, "rotation-seconds", opts.rotationSeconds, "developer key rotation period in seconds")
	if err := fs.Parse(args); err != nil {
		return opts, err
	}
	if fs.NArg() != 0 {
		return opts, fmt.Errorf("unexpected argument: %s", fs.Arg(0))
	}
	if strings.TrimSpace(opts.stateDir) == "" {
		return opts, errors.New("state-dir must not be empty")
	}
	if opts.rotationSeconds <= 0 {
		return opts, fmt.Errorf("rotation-seconds must be positive, got %d", opts.rotationSeconds)
	}
	return opts, nil
}

func runInit(args []string, stdin io.Reader, stdout io.Writer) error {
	opts, err := parseInitOptions(args)
	if err != nil {
		return err
	}
	return initState(opts, stdin, stdout)
}

func initState(opts initOptions, stdin io.Reader, stdout io.Writer) error {
	stateDir := filepath.Clean(opts.stateDir)
	configPath := filepath.Join(stateDir, configFileName)
	keyPath := filepath.Join(stateDir, signingKeyRelPath)
	pubPath := filepath.Join(stateDir, publicKeyRelPath)

	for _, path := range []string{configPath, keyPath, pubPath} {
		if _, err := os.Lstat(path); err == nil {
			return fmt.Errorf("refusing to overwrite existing file %s", path)
		} else if !errors.Is(err, os.ErrNotExist) {
			return fmt.Errorf("inspect %s: %w", path, err)
		}
	}

	password, generated, err := readAdminPassword(opts, stdin)
	if err != nil {
		return err
	}
	if password == "" {
		return errors.New("admin password must not be empty")
	}
	hash, err := bcrypt.GenerateFromPassword([]byte(password), bcrypt.DefaultCost)
	if err != nil {
		return fmt.Errorf("hash admin password: %w", err)
	}
	secret := make([]byte, rotationSecretBytes)
	if _, err := rand.Read(secret); err != nil {
		return fmt.Errorf("generate rotation secret: %w", err)
	}
	cfg := license.DefaultConfig()
	cfg.AdminPasswordHash = string(hash)
	cfg.RotationSecret = base64.StdEncoding.EncodeToString(secret)
	cfg.RotationSeconds = opts.rotationSeconds

	if err := os.MkdirAll(stateDir, 0o700); err != nil {
		return fmt.Errorf("create state directory %s: %w", stateDir, err)
	}
	if err := os.Chmod(stateDir, 0o700); err != nil {
		return fmt.Errorf("set state directory permissions %s: %w", stateDir, err)
	}

	var created []string
	cleanup := func() {
		for i := len(created) - 1; i >= 0; i-- {
			_ = os.Remove(created[i])
		}
	}

	pub, err := license.GenerateSigningKey(keyPath)
	if err != nil {
		return err
	}
	created = append(created, keyPath)
	if err := os.Chmod(filepath.Dir(keyPath), 0o700); err != nil {
		cleanup()
		return fmt.Errorf("set key directory permissions: %w", err)
	}

	pubPEM := license.EncodePublicKeyPEM(pub)
	if len(pubPEM) == 0 {
		cleanup()
		return errors.New("encode signing public key")
	}
	if err := writeExclusiveFile(pubPath, pubPEM, 0o600); err != nil {
		cleanup()
		return err
	}
	created = append(created, pubPath)

	if err := license.SaveConfig(configPath, cfg); err != nil {
		cleanup()
		return err
	}
	if err := os.Chmod(configPath, 0o600); err != nil {
		cleanup()
		return fmt.Errorf("set config permissions: %w", err)
	}

	if generated {
		fmt.Fprintf(stdout, "Admin password (shown once): %s\n", password)
	}
	return nil
}

func readAdminPassword(opts initOptions, stdin io.Reader) (string, bool, error) {
	if opts.adminPasswordStdin {
		if stdin == nil {
			return "", false, errors.New("--admin-password-stdin requires stdin")
		}
		line, err := bufio.NewReader(stdin).ReadString('\n')
		if err != nil && !errors.Is(err, io.EOF) {
			return "", false, fmt.Errorf("read admin password from stdin: %w", err)
		}
		line = strings.TrimSuffix(line, "\n")
		line = strings.TrimSuffix(line, "\r")
		if line == "" {
			return "", false, errors.New("admin password on stdin must not be empty")
		}
		return line, false, nil
	}
	password, err := generateAdminPassword(generatedPassLength)
	if err != nil {
		return "", false, err
	}
	return password, true, nil
}

func generateAdminPassword(length int) (string, error) {
	if length <= 0 {
		return "", errors.New("invalid generated password length")
	}
	limit := big.NewInt(int64(len(adminPasswordAlphabet)))
	out := make([]byte, length)
	for i := range out {
		n, err := rand.Int(rand.Reader, limit)
		if err != nil {
			return "", fmt.Errorf("generate admin password: %w", err)
		}
		out[i] = adminPasswordAlphabet[n.Int64()]
	}
	return string(out), nil
}

func writeExclusiveFile(path string, data []byte, perm os.FileMode) error {
	f, err := os.OpenFile(path, os.O_WRONLY|os.O_CREATE|os.O_EXCL, perm)
	if err != nil {
		return fmt.Errorf("create %s: %w", path, err)
	}
	remove := true
	defer func() {
		if remove {
			_ = os.Remove(path)
		}
	}()
	if err := f.Chmod(perm); err != nil {
		_ = f.Close()
		return fmt.Errorf("chmod %s: %w", path, err)
	}
	if _, err := f.Write(data); err != nil {
		_ = f.Close()
		return fmt.Errorf("write %s: %w", path, err)
	}
	if err := f.Sync(); err != nil {
		_ = f.Close()
		return fmt.Errorf("sync %s: %w", path, err)
	}
	if err := f.Close(); err != nil {
		return fmt.Errorf("close %s: %w", path, err)
	}
	remove = false
	return nil
}

func splitTrustedProxies(raw string) []string {
	var out []string
	for _, entry := range strings.Split(raw, ",") {
		if trimmed := strings.TrimSpace(entry); trimmed != "" {
			out = append(out, trimmed)
		}
	}
	return out
}

func buildHandler(stateDir, basePath string, trustedProxies []string) (http.Handler, error) {
	stateDir = filepath.Clean(stateDir)
	configPath := filepath.Join(stateDir, configFileName)
	cfg, err := license.LoadConfig(configPath)
	if err != nil {
		return nil, fmt.Errorf("load config %s: %w (initialize the service with setup-server.sh --init)", configPath, err)
	}

	keyPath := filepath.Join(stateDir, signingKeyRelPath)
	priv, err := license.LoadSigningKey(keyPath)
	if err != nil {
		return nil, fmt.Errorf("load signing key %s: %w (run setup-server.sh --init to create the key; existing keys are never regenerated)", keyPath, err)
	}

	server, err := license.NewServer(cfg, priv, trustedProxies, basePath)
	if err != nil {
		return nil, fmt.Errorf("create license server: %w", err)
	}
	admin := license.NewAdminServer(cfg, trustedProxies, basePath)

	mux := http.NewServeMux()
	admin.Register(mux)
	mux.Handle("/", server.Handler())
	return mux, nil
}

func runServer(args []string, stderr io.Writer) error {
	opts, err := parseServerOptions(args)
	if err != nil {
		return err
	}
	handler, err := buildHandler(opts.stateDir, opts.basePath, splitTrustedProxies(opts.trustedProxies))
	if err != nil {
		return err
	}

	logger := log.New(stderr, "license-server: ", log.LstdFlags|log.LUTC)
	httpServer := &http.Server{
		Addr:              opts.listen,
		Handler:           handler,
		ReadHeaderTimeout: 10 * time.Second,
		ReadTimeout:       30 * time.Second,
		WriteTimeout:      30 * time.Second,
		IdleTimeout:       120 * time.Second,
	}

	ctx, stop := signal.NotifyContext(context.Background(), syscall.SIGINT, syscall.SIGTERM)
	defer stop()

	errCh := make(chan error, 1)
	go func() {
		logger.Printf("listening on %s (base path %s, state dir %s)", opts.listen, opts.basePath, opts.stateDir)
		if err := httpServer.ListenAndServe(); err != nil && !errors.Is(err, http.ErrServerClosed) {
			errCh <- err
			return
		}
		errCh <- nil
	}()

	select {
	case err := <-errCh:
		if err != nil {
			return fmt.Errorf("serve: %w", err)
		}
		return nil
	case <-ctx.Done():
		logger.Printf("shutting down")
		shutdownCtx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
		defer cancel()
		if err := httpServer.Shutdown(shutdownCtx); err != nil {
			_ = httpServer.Close()
			return fmt.Errorf("shutdown: %w", err)
		}
		if err := <-errCh; err != nil {
			return fmt.Errorf("serve: %w", err)
		}
		return nil
	}
}
