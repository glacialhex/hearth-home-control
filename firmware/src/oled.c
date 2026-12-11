/*
 * oled.c - status screen on a 128x64 SSD1306 / SH1106 I2C OLED.
 *
 *   HOME CONTROL     ALARM          <- page 0
 *   27.5 C (large)   LIMIT 30 C     <- pages 1-2
 *   ---------------------------     <- page 3
 *   LAMP ON         PLUG OFF        <- page 4
 *   DOOR CLOSED     LOCKED          <- page 5
 *   MOTION          LIGHT 64%       <- page 6
 *   GAS 6%  /  !! TEMP ALARM !!     <- page 7
 *
 * The picture is drawn into a 1 KB frame buffer; oled_poll() sends one dirty
 * page (128 bytes, about 3 ms at 400 kHz) per main-loop pass, so the display
 * never holds up the protocol.
 */
#include "oled.h"
#include "config.h"
#include "i2c.h"
#include "strutil.h"

#if FEATURE_OLED

#define W 128
#define PAGES 8

static uint8_t s_fb[PAGES][W];
static uint8_t s_dirty;        /* bit per page */
static uint8_t s_addr;         /* 0 when no display was found */

/* Classic 5x7 font, ASCII 32 (' ') to 90 ('Z'); one byte per column, bit 0 at the top. */
static const uint8_t k_font[][5] = {
    {0x00,0x00,0x00,0x00,0x00}, {0x00,0x00,0x5F,0x00,0x00}, {0x00,0x07,0x00,0x07,0x00}, {0x14,0x7F,0x14,0x7F,0x14},
    {0x24,0x2A,0x7F,0x2A,0x12}, {0x23,0x13,0x08,0x64,0x62}, {0x36,0x49,0x55,0x22,0x50}, {0x00,0x05,0x03,0x00,0x00},
    {0x00,0x1C,0x22,0x41,0x00}, {0x00,0x41,0x22,0x1C,0x00}, {0x08,0x2A,0x1C,0x2A,0x08}, {0x08,0x08,0x3E,0x08,0x08},
    {0x00,0x50,0x30,0x00,0x00}, {0x08,0x08,0x08,0x08,0x08}, {0x00,0x60,0x60,0x00,0x00}, {0x20,0x10,0x08,0x04,0x02},
    {0x3E,0x51,0x49,0x45,0x3E}, {0x00,0x42,0x7F,0x40,0x00}, {0x42,0x61,0x51,0x49,0x46}, {0x21,0x41,0x45,0x4B,0x31},
    {0x18,0x14,0x12,0x7F,0x10}, {0x27,0x45,0x45,0x45,0x39}, {0x3C,0x4A,0x49,0x49,0x30}, {0x01,0x71,0x09,0x05,0x03},
    {0x36,0x49,0x49,0x49,0x36}, {0x06,0x49,0x49,0x29,0x1E}, {0x00,0x36,0x36,0x00,0x00}, {0x00,0x56,0x36,0x00,0x00},
    {0x00,0x08,0x14,0x22,0x41}, {0x14,0x14,0x14,0x14,0x14}, {0x41,0x22,0x14,0x08,0x00}, {0x02,0x01,0x51,0x09,0x06},
    {0x32,0x49,0x79,0x41,0x3E}, {0x7E,0x11,0x11,0x11,0x7E}, {0x7F,0x49,0x49,0x49,0x36}, {0x3E,0x41,0x41,0x41,0x22},
    {0x7F,0x41,0x41,0x22,0x1C}, {0x7F,0x49,0x49,0x49,0x41}, {0x7F,0x09,0x09,0x01,0x01}, {0x3E,0x41,0x41,0x51,0x32},
    {0x7F,0x08,0x08,0x08,0x7F}, {0x00,0x41,0x7F,0x41,0x00}, {0x20,0x40,0x41,0x3F,0x01}, {0x7F,0x08,0x14,0x22,0x41},
    {0x7F,0x40,0x40,0x40,0x40}, {0x7F,0x02,0x04,0x02,0x7F}, {0x7F,0x04,0x08,0x10,0x7F}, {0x3E,0x41,0x41,0x41,0x3E},
    {0x7F,0x09,0x09,0x09,0x06}, {0x3E,0x41,0x51,0x21,0x5E}, {0x7F,0x09,0x19,0x29,0x46}, {0x46,0x49,0x49,0x49,0x31},
    {0x01,0x01,0x7F,0x01,0x01}, {0x3F,0x40,0x40,0x40,0x3F}, {0x1F,0x20,0x40,0x20,0x1F}, {0x7F,0x20,0x18,0x20,0x7F},
    {0x63,0x14,0x08,0x14,0x63}, {0x03,0x04,0x78,0x04,0x03}, {0x61,0x51,0x49,0x45,0x43},
};
static const uint8_t k_degree[5] = {0x00,0x06,0x09,0x09,0x06};   /* drawn for '`' */

static const uint8_t *glyph(char c)
{
    if (c == '`') return k_degree;
    if (c >= 'a' && c <= 'z') c = (char)(c - 'a' + 'A');
    if (c < ' ' || c > 'Z') c = '?';
    return k_font[c - ' '];
}

/* Small text: 6 px per character, one page tall. Returns the next x. */
static uint32_t text(uint32_t x, uint32_t page, const char *s)
{
    while (*s && x + 5 <= W) {
        const uint8_t *g = glyph(*s++);
        for (uint32_t i = 0; i < 5; i++) s_fb[page][x + i] = g[i];
        x += 6;
    }
    return x;
}

/* Double-size text: 12 px per character, two pages tall. */
static uint32_t text2(uint32_t x, uint32_t page, const char *s)
{
    while (*s && x + 10 <= W) {
        const uint8_t *g = glyph(*s++);
        for (uint32_t i = 0; i < 5; i++) {
            uint16_t wide = 0;
            for (uint32_t b = 0; b < 8; b++) {
                if (g[i] & (1u << b)) wide |= (uint16_t)(3u << (2u * b));
            }
            for (uint32_t d = 0; d < 2; d++) {
                s_fb[page][x + 2 * i + d] = (uint8_t)wide;
                s_fb[page + 1][x + 2 * i + d] = (uint8_t)(wide >> 8);
            }
        }
        x += 12;
    }
    return x;
}

static uint32_t text_right(uint32_t page, const char *s)
{
    uint32_t n = 0;
    for (const char *p = s; *p; p++) n++;
    uint32_t x = n * 6 > W ? 0 : W - n * 6 + 1;
    return text(x, page, s);
}

static void invert_page(uint32_t page)
{
    for (uint32_t x = 0; x < W; x++) s_fb[page][x] ^= 0xFFu;
}

static bool command(const uint8_t *cmds, uint32_t n)
{
    return i2c_write(s_addr, 0x00, cmds, n);     /* control byte 0x00: commands follow */
}

bool oled_init(void)
{
    i2c_init();
    static const uint8_t addrs[] = {0x3C, 0x3D};
    for (uint32_t i = 0; i < sizeof addrs; i++) {
        if (i2c_write(addrs[i], 0x00, 0, 0)) { s_addr = addrs[i]; break; }
    }
    if (!s_addr) return false;

    static const uint8_t init[] = {
        0xAE,             /* display off */
        0xD5, 0x80,       /* clock divide */
        0xA8, 0x3F,       /* 64 rows */
        0xD3, 0x00,       /* no display offset */
        0x40,             /* start line 0 */
        0x8D, 0x14,       /* charge pump on (SSD1306; ignored by SH1106) */
        0x20, 0x02,       /* page addressing, which SH1106 also uses */
        0xA1, 0xC8,       /* flip so the header pins are at the top */
        0xDA, 0x12,       /* COM pins for 128x64 */
        0x81, 0xCF,       /* contrast */
        0xD9, 0xF1,       /* pre-charge */
        0xDB, 0x40,       /* VCOMH */
        0xA4, 0xA6,       /* show RAM, not inverted */
        0xAF,             /* display on */
    };
    if (!command(init, sizeof init)) { s_addr = 0; return false; }
    s_dirty = 0xFFu;
    return true;
}

bool oled_present(void) { return s_addr != 0; }

void oled_show(const oled_state_t *st)
{
    if (!s_addr) return;
    for (uint32_t p = 0; p < PAGES; p++)
        for (uint32_t x = 0; x < W; x++) s_fb[p][x] = 0;

    char v[16];
    char line[24];

    text(0, 0, "HOME CONTROL");
    if (st->alarm || st->gas_alarm) text_right(0, "ALARM");

    if (st->temp_valid) {
        fmt_tenths(v, st->temp_tenths);
        char *e = str_copy(line, v);
        str_copy(e, "`C");
        text2(0, 1, line);
    } else {
        text2(0, 1, "--.-`C");
    }
    text_right(1, "LIMIT");
    fmt_int(v, st->limit);
    str_copy(str_copy(line, v), "`C");
    text_right(2, line);

    for (uint32_t x = 0; x < W; x += 2) s_fb[3][x] = 0x08;   /* dotted rule */

    text(0, 4, st->lamp ? "LAMP ON" : "LAMP OFF");
    text_right(4, st->plug ? "PLUG ON" : "PLUG OFF");
    text(0, 5, st->door_open ? "DOOR OPEN" : "DOOR CLOSED");
    if (st->show_lock) text_right(5, st->locked ? "LOCKED" : "UNLOCKED");

    if (st->show_motion) text(0, 6, st->motion ? "MOTION" : "STILL");
    if (st->light >= 0) {
        fmt_int(v, st->light);
        str_copy(str_copy(str_copy(line, "LIGHT "), v), "%");
        text_right(6, line);
    }

    if (st->alarm) {
        text(10, 7, "!! TEMP ALARM !!");
        invert_page(7);
    } else if (st->gas_alarm) {
        text(16, 7, "!! GAS ALARM !!");
        invert_page(7);
    } else if (st->gas >= 0) {
        fmt_int(v, st->gas);
        str_copy(str_copy(str_copy(line, "GAS "), v), "%");
        text(0, 7, line);
    }

    s_dirty = 0xFFu;
}

void oled_poll(void)
{
    if (!s_addr || !s_dirty) return;
    uint32_t page = 0;
    while (!(s_dirty & (1u << page))) page++;
    s_dirty &= (uint8_t)~(1u << page);

    uint32_t col = OLED_COLUMN_OFFSET;
    uint8_t at[3] = {(uint8_t)(0xB0u | page), (uint8_t)(col & 0x0Fu), (uint8_t)(0x10u | (col >> 4))};
    if (!command(at, sizeof at) || !i2c_write(s_addr, 0x40, s_fb[page], W)) {
        s_addr = 0;          /* display unplugged: stop trying */
    }
}

#else

bool oled_init(void) { return false; }
bool oled_present(void) { return false; }
void oled_show(const oled_state_t *st) { (void)st; }
void oled_poll(void) { }

#endif
