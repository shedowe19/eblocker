#!/bin/bash
# sync helper: upload common + secrets + named scripts to guest /var/tmp/lc
set -e
source /var/lib/eblocker-vm/labs/lifecycle/vm-env.sh
cd /tmp/opencode/eblocker
W=/tmp/opencode/lifecycle-work
tools/vm/eblocker-vm.sh ssh 'mkdir -p /var/tmp/lc && chmod 700 /var/tmp/lc'
tools/vm/eblocker-vm.sh ssh 'cat > /var/tmp/lc/api_common.py' < "$W/api_common.py"
for n in p1 p2 p3 p4 p5 k0 k1; do
  tools/vm/eblocker-vm.sh ssh "cat > /var/tmp/lc/$n && chmod 600 /var/tmp/lc/$n" < "$W/sec/$n"
done
for f in "$@"; do
  tools/vm/eblocker-vm.sh ssh "cat > /var/tmp/lc/$(basename "$f")" < "$f"
done
