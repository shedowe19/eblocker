GO ?= go
GOTOOLCHAIN ?= auto
export GOTOOLCHAIN

OUT_DIR ?= build
GO_BUILD_FLAGS := -trimpath -ldflags="-s -w"
TARGETS := $(OUT_DIR)/eblocker-quic-proxy-amd64 $(OUT_DIR)/eblocker-quic-proxy-arm64

.PHONY: all test clean

all: $(TARGETS)

test:
	$(GO) test ./...

$(OUT_DIR)/eblocker-quic-proxy-amd64: $(wildcard *.go) go.mod go.sum
	@mkdir -p "$(OUT_DIR)"
	CGO_ENABLED=0 GOOS=linux GOARCH=amd64 $(GO) build $(GO_BUILD_FLAGS) -o "$@" .

$(OUT_DIR)/eblocker-quic-proxy-arm64: $(wildcard *.go) go.mod go.sum
	@mkdir -p "$(OUT_DIR)"
	CGO_ENABLED=0 GOOS=linux GOARCH=arm64 $(GO) build $(GO_BUILD_FLAGS) -o "$@" .

clean:
	rm -rf build
