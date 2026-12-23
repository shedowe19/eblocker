GO ?= go
# go.mod pins the minimum toolchain (go 1.27.5); let Go select/download it.
GOTOOLCHAIN ?= auto
export GOTOOLCHAIN

OUT_DIR ?= build

# Remove debug information and absolute build paths; CGO is disabled for a
# fully static Linux binary that runs on both glibc and musl based systems.
GO_BUILD_FLAGS := -trimpath -ldflags="-s -w"
TARGETS := $(OUT_DIR)/eblocker-tls-forwarder-amd64 $(OUT_DIR)/eblocker-tls-forwarder-arm64

.PHONY: all test clean

all: $(TARGETS)

test:
	$(GO) test ./...

$(OUT_DIR)/eblocker-tls-forwarder-amd64: $(wildcard *.go) go.mod go.sum
	@mkdir -p "$(OUT_DIR)"
	CGO_ENABLED=0 GOOS=linux GOARCH=amd64 $(GO) build $(GO_BUILD_FLAGS) -o "$@" .

$(OUT_DIR)/eblocker-tls-forwarder-arm64: $(wildcard *.go) go.mod go.sum
	@mkdir -p "$(OUT_DIR)"
	CGO_ENABLED=0 GOOS=linux GOARCH=arm64 $(GO) build $(GO_BUILD_FLAGS) -o "$@" .

clean:
	rm -rf build
