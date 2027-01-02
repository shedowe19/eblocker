GO ?= go
# go.mod pins the minimum toolchain (go 1.27.5); let Go select/download it.
GOTOOLCHAIN ?= auto
export GOTOOLCHAIN
export GOOS := linux

# Go needs a writable HOME (or explicit cache variables) to locate its build,
# module and toolchain caches. Root/sandbox Debian builds may run without HOME
# or with an unusable value; prefer a usable caller HOME, then the passwd home
# directory. If neither is usable, recipes create a temporary HOME and remove
# it when the recipe shell exits (see GO_ENV), so make never leaks cache
# directories, including for clean/-n or failed commands.
GO_HOME := $(shell if [ -n "$$HOME" ] && [ -d "$$HOME" ] && [ -w "$$HOME" ]; then printf '%s' "$$HOME"; else h=$$(getent passwd "$$(id -u)" 2>/dev/null | cut -d: -f6); if [ -n "$$h" ] && [ -d "$$h" ] && [ -w "$$h" ]; then printf '%s' "$$h"; fi; fi)
ifneq ($(strip $(GO_HOME)),)
export HOME := $(GO_HOME)
endif

GO_ENV = tmp_home=""; \
	if [ -z "$$HOME" ] || [ ! -d "$$HOME" ] || [ ! -w "$$HOME" ]; then \
		tmp_home="$$(mktemp -d)" || exit 1; \
		trap 'rm -rf "$$tmp_home"' EXIT HUP INT TERM; \
		HOME="$$tmp_home"; export HOME; \
	fi;

ARCH ?= $(shell dpkg-architecture -qDEB_HOST_ARCH)
DNS_HOME := $(DESTDIR)/opt/eblocker-coredns
UNBOUND_CONF_DIR := $(DESTDIR)/etc/unbound/unbound.conf.d
UNBOUND_DROPIN_DIR := $(DESTDIR)/usr/lib/systemd/system/unbound.service.d

# Remove debug information and absolute build paths:
GO_BUILD_FLAGS := -trimpath -ldflags="-s -w"

ifeq ($(ARCH),armhf)
    GOARCH := arm
else
    GOARCH := $(ARCH)
endif

all: eblocker-coredns

test:
	@$(GO_ENV) $(GO) test -count=1 ./...

clean:
	rm -f eblocker-coredns Corefile hosts

eblocker-coredns: eblocker-coredns.go configupdater.go domainfilter/setup.go domainfilter/domainfilter.go filterstats/setup.go filterstats/filterstats.go localzones/setup.go localzones/localzones.go localzones/cache.go localzones/stats.go localzones/validate.go resolverstats/setup.go resolverstats/resolverstats.go strictrefuse/setup.go cachestats/setup.go cachestats/cachestats.go go.mod go.sum
	@$(GO_ENV) GOARCH=$(GOARCH) CGO_ENABLED=0 $(GO) build $(GO_BUILD_FLAGS)

install: eblocker-coredns
	mkdir -p $(DNS_HOME) $(DNS_HOME)/bin
	cp eblocker-coredns $(DNS_HOME)/bin
	mkdir -p $(UNBOUND_CONF_DIR) $(UNBOUND_DROPIN_DIR)
	cp debian/eblocker-dnssec.conf $(UNBOUND_CONF_DIR)/eblocker-dnssec.conf
	cp debian/unbound.service.d/eblocker-hardening.conf $(UNBOUND_DROPIN_DIR)/eblocker-hardening.conf

package:
	@$(GO_ENV) dpkg-buildpackage -us -uc -b --host-arch=$(ARCH)
