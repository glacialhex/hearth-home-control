/*
 * strutil.c - tiny string helpers (no C library in this build).
 */
#include "strutil.h"

bool str_eq(const char *a, const char *b)
{
    while (*a && *a == *b) { a++; b++; }
    return *a == *b;
}

bool str_starts(const char *s, const char *prefix)
{
    while (*prefix) {
        if (*s++ != *prefix++) return false;
    }
    return true;
}

char *str_trim_upper(char *s)
{
    while (*s == ' ' || *s == '\t') s++;
    char *end = s;
    for (char *p = s; *p; p++) {
        if (*p >= 'a' && *p <= 'z') *p = (char)(*p - 'a' + 'A');
        if (*p != ' ' && *p != '\t') end = p + 1;
    }
    *end = '\0';
    return s;
}

bool parse_int(const char *s, int32_t *out)
{
    while (*s == ' ') s++;
    bool neg = false;
    if (*s == '-' || *s == '+') neg = (*s++ == '-');
    if (*s < '0' || *s > '9') return false;

    int32_t v = 0;
    int digits = 0;
    while (*s >= '0' && *s <= '9') {
        if (++digits > 6) return false;                /* keeps v far from overflow */
        v = v * 10 + (*s++ - '0');
    }
    while (*s == ' ') s++;
    if (*s != '\0') return false;
    *out = neg ? -v : v;
    return true;
}

char *fmt_int(char *dst, int32_t v)
{
    char tmp[12];
    int n = 0;
    uint32_t u = (v < 0) ? (uint32_t)(-(v + 1)) + 1u : (uint32_t)v;
    if (v < 0) *dst++ = '-';
    do { tmp[n++] = (char)('0' + u % 10u); u /= 10u; } while (u);
    while (n) *dst++ = tmp[--n];
    *dst = '\0';
    return dst;
}

char *fmt_tenths(char *dst, int32_t tenths)
{
    if (tenths < 0) { *dst++ = '-'; tenths = -tenths; }
    dst = fmt_int(dst, tenths / 10);
    *dst++ = '.';
    *dst++ = (char)('0' + tenths % 10);
    *dst = '\0';
    return dst;
}

char *str_copy(char *dst, const char *src)
{
    while (*src) *dst++ = *src++;
    *dst = '\0';
    return dst;
}
