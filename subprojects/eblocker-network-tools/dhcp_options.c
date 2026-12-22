#include "dhcp_options.h"

#include <string.h>

static const uint8_t DHCP_MAGIC_COOKIE[DHCP_MAGIC_COOKIE_LENGTH] = {0x63, 0x82, 0x53, 0x63};

static int parse_options(const uint8_t *options, size_t options_len,
                         uint8_t *hostname_out, size_t hostname_out_len,
                         int *hostname_len, int *overload) {
    if (options == NULL || options_len == 0) {
        return 0;
    }

    size_t i = 0;
    while (i < options_len) {
        uint8_t code = options[i++];

        if (code == DHCP_OPTION_PAD) {
            continue;
        }
        if (code == DHCP_OPTION_END) {
            break;
        }

        if (i >= options_len) {
            /* Missing length byte. */
            break;
        }
        uint8_t len = options[i++];

        if ((size_t)len > options_len - i) {
            /* Truncated option value. */
            break;
        }

        if (code == DHCP_OPTION_HOST_NAME) {
            if (len > 0 && *hostname_len < 0) {
                if (len > hostname_out_len || hostname_out == NULL) {
                    return -1;
                }
                memcpy(hostname_out, options + i, len);
                *hostname_len = len;
            }
        } else if (code == DHCP_OPTION_OVERLOAD && overload != NULL && len == 1) {
            *overload = options[i];
        }

        i += len;
    }

    return 0;
}

int dhcp_has_magic_cookie(const uint8_t *vend, size_t vend_len) {
    if (vend == NULL || vend_len < DHCP_MAGIC_COOKIE_LENGTH) {
        return 0;
    }
    return memcmp(vend, DHCP_MAGIC_COOKIE, DHCP_MAGIC_COOKIE_LENGTH) == 0;
}

int dhcp_parse_host_name(const uint8_t *vend, size_t vend_len,
                         const uint8_t *file, size_t file_len,
                         const uint8_t *sname, size_t sname_len,
                         uint8_t *out, size_t out_len) {
    if (!dhcp_has_magic_cookie(vend, vend_len)) {
        return -1;
    }

    int hostname_len = -1;
    int overload = 0;

    if (parse_options(vend + DHCP_MAGIC_COOKIE_LENGTH,
                      vend_len - DHCP_MAGIC_COOKIE_LENGTH,
                      out, out_len, &hostname_len, &overload) < 0) {
        return -1;
    }

    if (hostname_len < 0 && (overload & 1)) {
        if (parse_options(file, file_len, out, out_len, &hostname_len, NULL) < 0) {
            return -1;
        }
    }

    if (hostname_len < 0 && (overload & 2)) {
        if (parse_options(sname, sname_len, out, out_len, &hostname_len, NULL) < 0) {
            return -1;
        }
    }

    return hostname_len;
}

int dhcp_hex_encode(const uint8_t *data, size_t data_len, char *out, size_t out_len) {
    static const char hex_digits[] = "0123456789abcdef";

    if (out == NULL || (data == NULL && data_len > 0)) {
        return -1;
    }
    if (data_len > (SIZE_MAX - 1) / 2) {
        return -1;
    }
    if (out_len < data_len * 2 + 1) {
        return -1;
    }

    for (size_t i = 0; i < data_len; ++i) {
        out[2 * i] = hex_digits[(data[i] >> 4) & 0x0f];
        out[2 * i + 1] = hex_digits[data[i] & 0x0f];
    }
    out[data_len * 2] = '\0';

    return (int)(data_len * 2);
}
