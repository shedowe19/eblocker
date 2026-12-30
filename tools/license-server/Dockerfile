FROM golang:1.27.5-alpine AS build
WORKDIR /src
COPY go.mod go.sum ./
RUN go mod download
COPY main.go ./
COPY internal ./internal
RUN CGO_ENABLED=0 GOOS=linux go build -trimpath -ldflags="-s -w" -o /out/license-server .

FROM alpine:3.22
RUN addgroup -S -g 10001 license \
    && adduser -S -D -H -u 10001 -G license -s /sbin/nologin license \
    && mkdir -p /var/lib/eblocker-license \
    && chown 10001:10001 /var/lib/eblocker-license \
    && chmod 0700 /var/lib/eblocker-license
COPY --from=build /out/license-server /usr/local/bin/license-server
USER 10001:10001
EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=3s --start-period=5s --retries=3 \
    CMD wget -qO- http://127.0.0.1:8080/license/healthz || exit 1
ENTRYPOINT ["/usr/local/bin/license-server"]
CMD ["--listen", ":8080", "--base-path", "/license", "--state-dir", "/var/lib/eblocker-license", "--trusted-proxies", "10.0.17.138"]
