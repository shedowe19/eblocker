#!/usr/bin/env python3
"""Run a shell command inside an eBlocker VM through a QEMU guest-agent socket.

Usage:
  qga-exec.py /path/to/qga.sock 'systemctl is-system-running' [timeout]
  qga-exec.py /path/to/qga.sock --file /path/to/script.sh [timeout]

No credentials are needed; the socket is provided by QEMU
(-chardev socket,id=qga0,path=/path/to/qga.sock,... -device virtserialport,...).
On Proxmox the guest agent is reached with `qm guest exec <vmid> -- <cmd>` instead.
"""
import argparse
import base64
import json
import socket
import sys
import time


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("socket")
    ap.add_argument("command", nargs="?")
    ap.add_argument("--file")
    ap.add_argument("timeout", nargs="?", type=int, default=120)
    args = ap.parse_args()
    if args.file:
        with open(args.file, encoding="utf-8") as fh:
            command = fh.read()
    elif args.command:
        command = args.command
    else:
        ap.error("provide a command or --file")

    sock = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
    sock.settimeout(10)
    sock.connect(args.socket)
    buf = b""

    def recv_line():
        nonlocal buf
        while b"\n" not in buf:
            chunk = sock.recv(65536)
            if not chunk:
                return None
            buf += chunk
        line, buf = buf.split(b"\n", 1)
        return json.loads(line)

    def cmd(name, arguments=None):
        msg = {"execute": name}
        if arguments is not None:
            msg["arguments"] = arguments
        sock.sendall((json.dumps(msg) + "\n").encode())
        return recv_line()

    res = cmd("guest-exec", {"path": "/bin/sh", "arg": ["-c", command], "capture-output": True})
    if not res or "error" in res:
        print(f"QGA error: {res}", file=sys.stderr)
        return 1
    pid = res["return"]["pid"]
    deadline = time.time() + args.timeout
    while time.time() < deadline:
        st = cmd("guest-exec-status", {"pid": pid})["return"]
        if st.get("exited"):
            out = base64.b64decode(st.get("out-data", "")).decode(errors="replace")
            err = base64.b64decode(st.get("err-data", "")).decode(errors="replace")
            sys.stdout.write(out)
            if err.strip():
                sys.stderr.write("[stderr] " + err[:2000] + "\n")
            return int(st.get("exitcode", 0))
        time.sleep(0.25)
    print("timeout", file=sys.stderr)
    return 124


if __name__ == "__main__":
    raise SystemExit(main())
