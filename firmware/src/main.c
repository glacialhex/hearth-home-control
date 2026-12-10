/*
 * CSE322 Home Appliances Control - TM4C123GH6PM firmware
 *
 * Pin map (fixed by the course spec):
 *   PA2 lamp relay IN, PA3 plug relay IN, PA4 door switch,
 *   PE3/AIN0 LM35 OUT, PB0/U1Rx <- HC-05 TXD, PB1/U1Tx -> HC-05 RXD
 *
 * Protocol: ASCII lines ending in '\n', 9600 baud on the HC-05.
 *   app -> board : LAMP:0|1  PLUG:0|1  LIMIT:n  STATUS?
 *   board -> app : TEMP:27.5 (every second)  DOOR:OPEN|CLOSED  ALARM:0|1  ACK:<command>
 *
 * Every line the board sends goes to the HC-05 and to the USB virtual COM port,
 * and commands are accepted from both, so the board can be tested over USB alone.
 */
#include <stdbool.h>
#include <stdint.h>

#include "config.h"
#include "io.h"
#include "storage.h"
#include "strutil.h"
#include "system.h"
#include "temp.h"
#include "tm4c123_regs.h"
#include "uart.h"

#define LINE_MAX 48

typedef struct {
    char buf[LINE_MAX];
    uint8_t len;
    bool overflow;
} line_reader_t;

static line_reader_t s_reader[PORT_COUNT];

static int32_t s_limit = TEMP_LIMIT_DEFAULT;
static int32_t s_temp_tenths;
static bool s_temp_valid;
static bool s_alarm;

/* ---------------------------------------------------------------- output */

static void send_line(const char *text)
{
    uart_write(PORT_BT, text);
    uart_write(PORT_BT, "\n");
    uart_write(PORT_USB, text);
    uart_write(PORT_USB, "\r\n");
}

/* Lines starting with '#' are diagnostics, sent to USB only. */
static void debug_line(const char *text)
{
    uart_write(PORT_USB, "# ");
    uart_write(PORT_USB, text);
    uart_write(PORT_USB, "\r\n");
}

static void send_kv(const char *key, const char *value)
{
    char line[LINE_MAX + 16];
    char *p = str_copy(line, key);
    str_copy(p, value);
    send_line(line);
}

static void send_temp(void)
{
    char v[12];
    fmt_tenths(v, s_temp_tenths);
    send_kv("TEMP:", v);
}

static void send_int(const char *key, int32_t value)
{
    char v[12];
    fmt_int(v, value);
    send_kv(key, v);
}

static void update_leds(void)
{
    leds_show(relay_get(RELAY_LAMP), relay_get(RELAY_PLUG), s_alarm);
}

/* ---------------------------------------------------------------- alarm */

static void evaluate_alarm(void)
{
    if (!s_temp_valid) return;
    bool above = s_temp_tenths > s_limit * 10;   /* ALARM:0 when back at the limit or below */
    if (above == s_alarm) return;
    s_alarm = above;
    send_kv("ALARM:", s_alarm ? "1" : "0");
    update_leds();
}

/* ---------------------------------------------------------------- commands */

static void send_status(void)
{
    send_kv("LAMP:", relay_get(RELAY_LAMP) ? "1" : "0");
    send_kv("PLUG:", relay_get(RELAY_PLUG) ? "1" : "0");
    send_kv("DOOR:", door_is_open() ? "OPEN" : "CLOSED");
    if (s_temp_valid) send_temp();
    send_kv("ALARM:", s_alarm ? "1" : "0");
    send_int("LIMIT:", s_limit);
#if FEATURE_PIR
    send_kv("MOTION:", pir_motion() ? "1" : "0");
#endif
}

static void set_relay(relay_t r, bool on)
{
    relay_set(r, on);
    update_leds();
}

static void handle_command(char *raw)
{
    char *cmd = str_trim_upper(raw);
    if (*cmd == '\0') return;

    int32_t value;
    bool ok = true;

    if (str_eq(cmd, "LAMP:1"))       set_relay(RELAY_LAMP, true);
    else if (str_eq(cmd, "LAMP:0"))  set_relay(RELAY_LAMP, false);
    else if (str_eq(cmd, "PLUG:1"))  set_relay(RELAY_PLUG, true);
    else if (str_eq(cmd, "PLUG:0"))  set_relay(RELAY_PLUG, false);
    else if (str_starts(cmd, "LIMIT:") && parse_int(cmd + 6, &value)
             && value >= TEMP_LIMIT_MIN && value <= TEMP_LIMIT_MAX) {
        s_limit = value;
        storage_save_limit(value);
    }
    else if (str_eq(cmd, "STATUS?")) { /* handled below, after the ACK */ }
    else ok = false;

    if (!ok) {
        send_kv("ERR:", cmd);
        return;
    }

    send_kv("ACK:", cmd);
    if (str_eq(cmd, "STATUS?")) send_status();
    if (str_starts(cmd, "LIMIT:")) evaluate_alarm();   /* new limit may change the alarm now */
}

/* Collect characters into lines; '\r' is ignored so CRLF senders work too. */
static void poll_port(port_t p)
{
    line_reader_t *r = &s_reader[p];
    int c;
    while ((c = uart_getc(p)) >= 0) {
        if (c == '\r') continue;
        if (c == '\n') {
            if (!r->overflow) {
                r->buf[r->len] = '\0';
                handle_command(r->buf);
            }
            r->len = 0;
            r->overflow = false;
        } else if (r->len < LINE_MAX - 1) {
            r->buf[r->len++] = (char)c;
        } else {
            r->overflow = true;          /* drop the whole over-long line */
        }
    }
}

/* ---------------------------------------------------------------- main */

int main(void)
{
    system_clock_init();
    systick_init();
    io_init();                           /* relays OFF before anything else */
    uart_init_all();
    temp_init();

    bool eeprom_ok = storage_init();
    int32_t stored;
    if (eeprom_ok && storage_load_limit(&stored)) s_limit = stored;

    bool wdt_reset = system_reset_was_watchdog();
    irq_enable_all();
    watchdog_init();

    debug_line("CSE322 home control firmware " FW_VERSION);
    debug_line("Commands: LAMP:0|1 PLUG:0|1 LIMIT:n STATUS?");
    if (wdt_reset) debug_line("previous reset was caused by the watchdog");
    if (!eeprom_ok) debug_line("EEPROM unavailable, limit will not be saved");

    s_temp_tenths = temp_read_now_tenths();
    s_temp_valid = true;
    update_leds();

    uint32_t report_ms = millis();

    for (;;) {
        watchdog_feed();

        for (port_t p = 0; p < PORT_COUNT; p++) poll_port(p);

        temp_poll();
        if (every_ms(&report_ms, 1000)) {
            int32_t t;
            if (temp_take_average(&t)) s_temp_tenths = t;
            send_temp();
            evaluate_alarm();
        }

        bool open;
        if (door_poll(&open)) {
            send_kv("DOOR:", open ? "OPEN" : "CLOSED");
#if BUZZER_DOOR_CHIME
            buzzer_chirp(80);
#endif
        }

        uint32_t pressed = buttons_poll();
        if (pressed & BTN_SW1) {
            set_relay(RELAY_LAMP, !relay_get(RELAY_LAMP));
            send_kv("LAMP:", relay_get(RELAY_LAMP) ? "1" : "0");
        }
        if (pressed & BTN_SW2) {
            set_relay(RELAY_PLUG, !relay_get(RELAY_PLUG));
            send_kv("PLUG:", relay_get(RELAY_PLUG) ? "1" : "0");
        }

        bool motion;
        if (pir_poll(&motion)) send_kv("MOTION:", motion ? "1" : "0");

        buzzer_update(s_alarm);
    }
}
