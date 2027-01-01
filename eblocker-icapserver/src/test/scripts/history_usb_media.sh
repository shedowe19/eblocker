#!/bin/bash
# Exercise only media discovery with synthetic mount tables (no root, no USB).
set -euo pipefail
script=$(dirname "$0")/../../main/package/scripts/history_usb
usb=/opt/eblocker-icap/mnt
source <(sed -n '/^media() {$/,/^}$/p' "$script")
findmnt() {
    [[ "$*" == "-rn -M $usb -o SOURCE,FSTYPE,MAJ:MIN,FSROOT" ]] || return 1
    printf '%s\n' "$table"
}
lsblk() {
    case "$*" in
        '-dnro PKNAME /dev/sda1') echo sda ;;
        '-dnro TRAN /dev/sda') echo "$transport" ;;
        *) return 1 ;;
    esac
}
transport=usb
one='/dev/sda1 vfat 8:1 /'
for table in "$one" "$one"$'\n'"$one" '/dev/sda1 exfat 8:1 /'; do
    [[ $(media) == 8:1 ]]
done
for table in '' '/dev/sda1 ext4 8:1 /' '/dev/sda1 vfat 8:1 /sub' \
        "$one"$'\n/dev/sda1 vfat 8:2 /' "$one"$'\n/dev/sdb1 vfat 8:17 /' \
        "$one"$'\n/dev/sda1 exfat 8:1 /'; do
    if media; then exit 1; fi
done
transport=sata
table=$one
if media; then exit 1; fi
echo '10 media checks passed'
