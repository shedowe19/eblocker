TARGET_ARCH :=$(shell uname -m)

all: arp_read arp_write dhcp_discover script_wrapper

arp_read: arp_read.c dhcp_options.c dhcp_options.h dhcp.h
	gcc -std=gnu11 -o arp_read arp_read.c dhcp_options.c -lpcap -lhiredis

arp_write: arp_write.c
	gcc -std=gnu11 -o arp_write arp_write.c -lnet -lhiredis

dhcp_discover: dhcp_discover.c
	gcc -o dhcp_discover dhcp_discover.c -lnet -lpcap

script_wrapper: script_wrapper.c
	gcc -o script_wrapper script_wrapper.c

dhcp_options_test: dhcp_options.c dhcp_options.h dhcp_options_test.c
	gcc -std=c11 -Wall -Wextra -Werror -o dhcp_options_test dhcp_options.c dhcp_options_test.c

test: dhcp_options_test
	./dhcp_options_test

# Where to put executable commands on 'make install'?
BIN = $(DESTDIR)/opt/eblocker-network/bin
SYSTEMD = $(DESTDIR)/lib/systemd/system

install: all
	install -d $(BIN)
	install ./arp_read $(BIN)
	install ./arp_write $(BIN)
	install ./dhcp_discover $(BIN)
	install ./script_wrapper $(BIN)
	install -d $(SYSTEMD)
	install -m 644 ./etc/arpwrite.service $(SYSTEMD)
	install -m 644 ./etc/arpread.service $(SYSTEMD)

clean:
	rm -f arp_read arp_write dhcp_discover script_wrapper dhcp_options_test

package:
	dpkg-buildpackage -us -uc

