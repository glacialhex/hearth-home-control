#ifndef STRUTIL_H
#define STRUTIL_H

#include <stdbool.h>
#include <stdint.h>

bool str_eq(const char *a, const char *b);
bool str_starts(const char *s, const char *prefix);
char *str_trim_upper(char *s);                         /* in place; returns the trimmed start */
bool parse_int(const char *s, int32_t *out);           /* optional sign, digits, nothing else */
char *fmt_int(char *dst, int32_t v);                   /* returns end of written text */
char *fmt_tenths(char *dst, int32_t tenths);           /* 275 -> "27.5", -12 -> "-1.2" */
char *str_copy(char *dst, const char *src);            /* returns end of written text */

#endif
