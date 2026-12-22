#ifndef DHCP_OPTIONS_H
#define DHCP_OPTIONS_H

#include <stddef.h>
#include <stdint.h>

#define DHCP_OPTION_PAD 0
#define DHCP_OPTION_HOST_NAME 12
#define DHCP_OPTION_OVERLOAD 52
#define DHCP_OPTION_END 255

#define DHCP_MAGIC_COOKIE_LENGTH 4
#define DHCP_MAX_HOSTNAME_LENGTH 255
#define DHCP_HOSTNAME_HEX_LENGTH (DHCP_MAX_HOSTNAME_LENGTH * 2)
#define DHCP_HOSTNAME_HEX_BUFFER_SIZE (DHCP_HOSTNAME_HEX_LENGTH + 1)

/*
 * Returns non-zero if vend starts with the DHCP magic cookie.
 */
int dhcp_has_magic_cookie(const uint8_t *vend, size_t vend_len);

/*
 * Parses DHCP options and extracts option 12 (host name).
 *
 * vend must point to the BOOTP vendor area including the 4-byte magic cookie.
 * Options are read from vend + 4. If option 52 (option overload) is present,
 * file and/or sname are parsed as additional raw option areas (without a
 * magic cookie).
 *
 * At most out_len bytes are copied to out. No NUL terminator is appended.
 * Returns the host name length (1..255) on success, or -1 if no valid,
 * non-empty host name was found. Malformed or truncated options never cause
 * reads beyond the supplied buffer lengths.
 */
int dhcp_parse_host_name(const uint8_t *vend, size_t vend_len,
                         const uint8_t *file, size_t file_len,
                         const uint8_t *sname, size_t sname_len,
                         uint8_t *out, size_t out_len);

/*
 * Encodes data_len bytes as lowercase hex and NUL-terminates out.
 * out_len must be at least data_len * 2 + 1.
 * Returns the number of hex characters written or -1 on invalid input.
 */
int dhcp_hex_encode(const uint8_t *data, size_t data_len, char *out, size_t out_len);

#endif
