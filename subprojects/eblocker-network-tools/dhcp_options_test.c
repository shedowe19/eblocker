#include "dhcp_options.h"

#include <stdio.h>
#include <stdlib.h>
#include <string.h>

static int tests_run = 0;

#define ASSERT(condition) \
    do { \
        if (!(condition)) { \
            fprintf(stderr, "%s:%d: assertion failed: %s\n", __FILE__, __LINE__, #condition); \
            exit(1); \
        } \
    } while (0)

#define RUN_TEST(test) \
    do { \
        ++tests_run; \
        test(); \
    } while (0)

static const uint8_t COOKIE[4] = {0x63, 0x82, 0x53, 0x63};

static void test_magic_cookie(void) {
    ASSERT(dhcp_has_magic_cookie(COOKIE, sizeof(COOKIE)));
    ASSERT(!dhcp_has_magic_cookie(COOKIE, 3));
    ASSERT(!dhcp_has_magic_cookie(NULL, 4));
    uint8_t bad[4] = {0x63, 0x82, 0x53, 0x64};
    ASSERT(!dhcp_has_magic_cookie(bad, sizeof(bad)));
}

static void test_parse_simple_hostname(void) {
    uint8_t options[] = {
        0x63, 0x82, 0x53, 0x63,
        12, 4, 'h', 'o', 's', 't',
        255
    };
    uint8_t hostname[DHCP_MAX_HOSTNAME_LENGTH];
    int len = dhcp_parse_host_name(options, sizeof(options), NULL, 0, NULL, 0,
                                   hostname, sizeof(hostname));
    ASSERT(len == 4);
    ASSERT(memcmp(hostname, "host", 4) == 0);
}

static void test_parse_missing_hostname(void) {
    uint8_t options[] = {
        0x63, 0x82, 0x53, 0x63,
        53, 1, 1,
        1, 4, 255, 255, 255, 0,
        255
    };
    uint8_t hostname[DHCP_MAX_HOSTNAME_LENGTH];
    int len = dhcp_parse_host_name(options, sizeof(options), NULL, 0, NULL, 0,
                                   hostname, sizeof(hostname));
    ASSERT(len == -1);
}

static void test_parse_multiple_options_pad_end(void) {
    uint8_t options[] = {
        0x63, 0x82, 0x53, 0x63,
        0,                      /* pad */
        53, 1, 1,
        0,                      /* pad */
        12, 3, 'a', 'b', 'c',
        0,                      /* pad before end */
        255,
        12, 4, 'b', 'a', 'd', '!' /* ignored after end */
    };
    uint8_t hostname[DHCP_MAX_HOSTNAME_LENGTH];
    int len = dhcp_parse_host_name(options, sizeof(options), NULL, 0, NULL, 0,
                                   hostname, sizeof(hostname));
    ASSERT(len == 3);
    ASSERT(memcmp(hostname, "abc", 3) == 0);
}

static void test_parse_truncated_option(void) {
    uint8_t options[] = {
        0x63, 0x82, 0x53, 0x63,
        12, 10, 'a', 'b', 'c'
    };
    uint8_t hostname[DHCP_MAX_HOSTNAME_LENGTH];
    ASSERT(dhcp_parse_host_name(options, sizeof(options), NULL, 0, NULL, 0,
                                hostname, sizeof(hostname)) == -1);

    uint8_t missing_length[] = {
        0x63, 0x82, 0x53, 0x63,
        12
    };
    ASSERT(dhcp_parse_host_name(missing_length, sizeof(missing_length), NULL, 0, NULL, 0,
                                hostname, sizeof(hostname)) == -1);
}

static void test_parse_empty_and_overlong_values(void) {
    uint8_t empty[] = {
        0x63, 0x82, 0x53, 0x63,
        12, 0,
        255
    };
    uint8_t hostname[DHCP_MAX_HOSTNAME_LENGTH];
    ASSERT(dhcp_parse_host_name(empty, sizeof(empty), NULL, 0, NULL, 0,
                                hostname, sizeof(hostname)) == -1);

    uint8_t max_packet[4 + 2 + 255 + 1];
    memcpy(max_packet, COOKIE, 4);
    max_packet[4] = 12;
    max_packet[5] = 255;
    memset(max_packet + 6, 'x', 255);
    max_packet[4 + 2 + 255] = 255;

    uint8_t max_hostname[DHCP_MAX_HOSTNAME_LENGTH];
    int len = dhcp_parse_host_name(max_packet, sizeof(max_packet), NULL, 0, NULL, 0,
                                   max_hostname, sizeof(max_hostname));
    ASSERT(len == 255);
    ASSERT(memcmp(max_hostname, max_packet + 6, 255) == 0);

    uint8_t too_small[10];
    ASSERT(dhcp_parse_host_name(max_packet, sizeof(max_packet), NULL, 0, NULL, 0,
                                too_small, sizeof(too_small)) == -1);
}

static void test_parse_truncated_hostname_length(void) {
    /* The length byte is 255, but only 4 bytes of value are in the buffer. */
    uint8_t packet[4 + 2 + 4];
    memcpy(packet, COOKIE, 4);
    packet[4] = 12;
    packet[5] = 255;
    memcpy(packet + 6, "abcd", 4);

    uint8_t hostname[DHCP_MAX_HOSTNAME_LENGTH];
    ASSERT(dhcp_parse_host_name(packet, sizeof(packet), NULL, 0, NULL, 0,
                                hostname, sizeof(hostname)) == -1);
}

static void test_parse_without_cookie_and_short_buffers(void) {
    uint8_t hostname[DHCP_MAX_HOSTNAME_LENGTH];
    uint8_t options[] = {12, 4, 'h', 'o', 's', 't', 255};
    ASSERT(dhcp_parse_host_name(options, sizeof(options), NULL, 0, NULL, 0,
                                hostname, sizeof(hostname)) == -1);
    ASSERT(dhcp_parse_host_name(COOKIE, sizeof(COOKIE), NULL, 0, NULL, 0,
                                hostname, sizeof(hostname)) == -1);
    ASSERT(dhcp_parse_host_name(COOKIE, 3, NULL, 0, NULL, 0,
                                hostname, sizeof(hostname)) == -1);
    ASSERT(dhcp_parse_host_name(NULL, 0, NULL, 0, NULL, 0,
                                hostname, sizeof(hostname)) == -1);
}

static void test_parse_option_overload(void) {
    uint8_t main_options[] = {
        0x63, 0x82, 0x53, 0x63,
        52, 1, 1, /* file contains options */
        255
    };
    uint8_t file_options[] = {12, 4, 'f', 'i', 'l', 'e', 255};
    uint8_t hostname[DHCP_MAX_HOSTNAME_LENGTH];

    int len = dhcp_parse_host_name(main_options, sizeof(main_options),
                                   file_options, sizeof(file_options), NULL, 0,
                                   hostname, sizeof(hostname));
    ASSERT(len == 4);
    ASSERT(memcmp(hostname, "file", 4) == 0);

    uint8_t main_sname[] = {
        0x63, 0x82, 0x53, 0x63,
        52, 1, 2, /* sname contains options */
        255
    };
    uint8_t sname_options[] = {12, 5, 's', 'n', 'a', 'm', 'e', 255};
    len = dhcp_parse_host_name(main_sname, sizeof(main_sname),
                               NULL, 0, sname_options, sizeof(sname_options),
                               hostname, sizeof(hostname));
    ASSERT(len == 5);
    ASSERT(memcmp(hostname, "sname", 5) == 0);

    uint8_t main_both[] = {
        0x63, 0x82, 0x53, 0x63,
        52, 1, 3, /* file and sname contain options */
        255
    };
    uint8_t file_without_name[] = {53, 1, 1, 255};
    len = dhcp_parse_host_name(main_both, sizeof(main_both),
                               file_without_name, sizeof(file_without_name),
                               sname_options, sizeof(sname_options),
                               hostname, sizeof(hostname));
    ASSERT(len == 5);
    ASSERT(memcmp(hostname, "sname", 5) == 0);
}

static void test_parse_overload_malformed(void) {
    uint8_t main_options[] = {
        0x63, 0x82, 0x53, 0x63,
        52, 2, 1, 0, /* invalid overload length ignored */
        255
    };
    uint8_t file_options[] = {12, 4, 'f', 'i', 'l', 'e', 255};
    uint8_t hostname[DHCP_MAX_HOSTNAME_LENGTH];
    ASSERT(dhcp_parse_host_name(main_options, sizeof(main_options),
                                file_options, sizeof(file_options), NULL, 0,
                                hostname, sizeof(hostname)) == -1);

    uint8_t main_valid[] = {
        0x63, 0x82, 0x53, 0x63,
        52, 1, 1,
        255
    };
    uint8_t file_truncated[] = {12, 10, 'f'};
    ASSERT(dhcp_parse_host_name(main_valid, sizeof(main_valid),
                                file_truncated, sizeof(file_truncated), NULL, 0,
                                hostname, sizeof(hostname)) == -1);
}

static void test_hex_encode(void) {
    uint8_t data[] = {0x00, 0x0f, 0xa5, 0xff, 0x12};
    char out[DHCP_HOSTNAME_HEX_BUFFER_SIZE];
    int len = dhcp_hex_encode(data, sizeof(data), out, sizeof(out));
    ASSERT(len == 10);
    ASSERT(strcmp(out, "000fa5ff12") == 0);

    ASSERT(dhcp_hex_encode(data, 0, out, sizeof(out)) == 0);
    ASSERT(out[0] == '\0');

    char too_small[10];
    ASSERT(dhcp_hex_encode(data, sizeof(data), too_small, sizeof(too_small)) == -1);
    ASSERT(dhcp_hex_encode(data, sizeof(data), out, 10) == -1);

    uint8_t max_data[DHCP_MAX_HOSTNAME_LENGTH];
    memset(max_data, 0xab, sizeof(max_data));
    char max_out[DHCP_HOSTNAME_HEX_BUFFER_SIZE];
    ASSERT(dhcp_hex_encode(max_data, sizeof(max_data), max_out, sizeof(max_out)) == 510);
    ASSERT(strlen(max_out) == 510);
    ASSERT(memcmp(max_out, "abab", 4) == 0);
    ASSERT(max_out[510] == '\0');
}

static void test_hostname_with_control_bytes(void) {
    uint8_t options[] = {
        0x63, 0x82, 0x53, 0x63,
        12, 5, 'a', '\n', 0x00, '/', 'b',
        255
    };
    uint8_t hostname[DHCP_MAX_HOSTNAME_LENGTH];
    int len = dhcp_parse_host_name(options, sizeof(options), NULL, 0, NULL, 0,
                                   hostname, sizeof(hostname));
    ASSERT(len == 5);
    ASSERT(memcmp(hostname, "a\n\0/b", 5) == 0);
}

int main(void) {
    RUN_TEST(test_magic_cookie);
    RUN_TEST(test_parse_simple_hostname);
    RUN_TEST(test_parse_missing_hostname);
    RUN_TEST(test_parse_multiple_options_pad_end);
    RUN_TEST(test_parse_truncated_option);
    RUN_TEST(test_parse_empty_and_overlong_values);
    RUN_TEST(test_parse_truncated_hostname_length);
    RUN_TEST(test_parse_without_cookie_and_short_buffers);
    RUN_TEST(test_parse_option_overload);
    RUN_TEST(test_parse_overload_malformed);
    RUN_TEST(test_hex_encode);
    RUN_TEST(test_hostname_with_control_bytes);

    printf("dhcp_options_test: %d tests passed\n", tests_run);
    return 0;
}
