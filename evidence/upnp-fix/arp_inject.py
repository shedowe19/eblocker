#!/usr/bin/env python3
import socket, struct, sys, time

iface = "ebupnp-c0"
duration = float(sys.argv[1]) if len(sys.argv) > 1 else 120.0
start = time.time()
# wait for interface
while time.time() - start < 30:
    try:
        ifindex = socket.if_nametoindex(iface)
        break
    except OSError:
        time.sleep(0.2)
else:
    print("arp-inject: interface not found", flush=True)
    sys.exit(1)

sock = socket.socket(socket.AF_PACKET, socket.SOCK_RAW, socket.htons(0x0806))
sock.bind((iface, 0))
targets = [("52:54:00:eb:20:04", "192.168.77.50")]
for i in range(1, 9):
    targets.append((f"52:54:00:eb:21:{i:02x}", f"192.168.77.{150+i}"))
count = 0
printed = False
while time.time() - start < duration:
    for mac_s, ip_s in targets:
        mac = bytes.fromhex(mac_s.replace(":", ""))
        src_ip = socket.inet_aton(ip_s)
        eth = b"\xff"*6 + mac + struct.pack("!H", 0x0806)
        arp = struct.pack("!HHBBH", 1, 0x0800, 6, 4, 1) + mac + src_ip + b"\x00"*6 + src_ip
        sock.send(eth + arp)
        count += 1
    if not printed:
        print(f"arp-inject: started on {iface} (ifindex {ifindex}), {len(targets)} devices", flush=True)
        printed = True
    time.sleep(0.5)
print(f"arp-inject: sent {count} gratuitous ARP frames over {duration:.0f}s", flush=True)
