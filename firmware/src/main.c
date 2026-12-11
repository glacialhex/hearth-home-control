/*
 * CSE322 Home Appliances Control - TM4C123GH6PM firmware
 *
 * Pin map (fixed by the course spec):
 *   PA2 lamp relay IN, PA3 plug relay IN, PA4 door switch,
 *   PE3/AIN0 LM35 OUT, PB0/U1Rx <- HC-05 TXD, PB1/U1Tx -> HC-05 RXD
 * Extras (see config.h): PE4/PE5 HM-10 BLE, PA5 PIR, PA6 buzzer, PB2/PB3 OLED,
 *   PB4 servo latch, PE2 light sensor, PE1 gas sensor.
 *
 * Protocol: ASCII lines ending in '\n', 9600 baud on the HC-05 and the HM-10.
 *   app -> board : LAMP:0|1  PLUG:0|1  LIMIT:n  STATUS?        (spec)
 *                  LOCK:0|1  EXT:0|1                            (extras)
 *   board -> app : TEMP:27.5 (every second)  DOOR:OPEN|CLOSED  ALARM:0|1  ACK:<command>
 *
 * Three links: USB (UART0), HC-05 (UART1), HM-10 (UART5). Commands are accepted
 * from all of them. Spec messages go to all of them. Extra messages (MOTION, LIGHT,
 * GAS, LOCK, ...) go only to links with "extras" on: USB and BLE from boot, the
 * HC-05 after it sends EXT:1, so a spec test tool on the HC-05 sees spec lines only.
 */
#include <stdbool.h>
#include <stdint.h>

#include "config.h"
#include "io.h"
#include "oled.h"
#include "sensors.h"
#include "servo.h"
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
static bool s_gas_alarm;
static int32_t s_light_sent = -100, s_gas_sent = -100;

/* Which links get the extra (non-spec) messages. */
static bool s_ext[PORT_COUNT] = {
    [PORT_USB] = true,
    [PORT_BT]  = false,
    [PORT_BLE] = true,
};

/* Where a message goes. */
#define TO_ALL   (-1)   /* spec messages: every link */
#define TO_EXT   (-2)   /* extras: links with EXT on */

/* ---------------------------------------------------------------- output */

static void put_line(port_t p, const char *text)
{
    uart_write(p, text);
    uart_write(p, p == PORT_USB ? "\r\n" : "\n");
}

/* target: TO_ALL, TO_EXT, or one port */
static void send_to(int target, const char *text)
{
    for (port_t p = 0; p < PORT_COUNT; p++) {
        if (target == TO_ALL || (target == TO_EXT && s_ext[p]) || target == (int)p) put_line(p, text);
    }
}

/* Lines starting with '#' are diagnostics, sent to USB only. */
static void debug_line(const char *text)
{
    uart_write(PORT_USB, "# ");
    uart_write(PORT_USB, text);
    uart_write(PORT_USB, "\r\n");
}

static void send_kv(int target, const char *key, const char *value)
{
    char line[LINE_MAX + 16];
    str_copy(str_copy(line, key), value);
    send_to(target, line);
}

static void send_int(int target, const char *key, int32_t value)
{
    char v[12];
    fmt_int(v, value);
    send_kv(target, key, v);
}

static void send_temp(int target)
{
    char v[12];
    fmt_tenths(v, s_temp_tenths);
    send_kv(target, "TEMP:", v);
}

static void update_leds(void)
{
    leds_show(relay_get(RELAY_LAMP), relay_get(RELAY_PLUG), s_alarm || s_gas_alarm);
}

static void refresh_display(void)
{
    oled_state_t st = {
        .temp_tenths = s_temp_tenths,
        .temp_valid = s_temp_valid,
        .limit = s_limit,
        .alarm = s_alarm,
        .lamp = relay_get(RELAY_LAMP),
        .plug = relay_get(RELAY_PLUG),
        .door_open = door_is_open(),
        .show_lock = FEATURE_SERVO,
        .locked = servo_locked(),
        .show_motion = FEATURE_PIR,
        .motion = pir_motion(),
        .light = sensors_light(),
        .gas = sensors_gas(),
        .gas_alarm = s_gas_alarm,
    };
    oled_show(&st);
}

/* ---------------------------------------------------------------- alarm */

static void evaluate_alarm(void)
{
    if (!s_temp_valid) return;
    bool above = s_temp_tenths > s_limit * 10;   /* ALARM:0 when back at the limit or below */
    if (above == s_alarm) return;
    s_alarm = above;
    send_kv(TO_ALL, "ALARM:", s_alarm ? "1" : "0");
    update_leds();
    refresh_display();
}

/* ---------------------------------------------------------------- commands */

/* STATUS? reply, to the link that asked. Spec lines first, then the extras. */
static void send_status(port_t p)
{
    send_kv(p, "LAMP:", relay_get(RELAY_LAMP) ? "1" : "0");
    send_kv(p, "PLUG:", relay_get(RELAY_PLUG) ? "1" : "0");
    send_kv(p, "DOOR:", door_is_open() ? "OPEN" : "CLOSED");
    if (s_temp_valid) send_temp(p);
    send_kv(p, "ALARM:", s_alarm ? "1" : "0");
    if (!s_ext[p]) return;

    send_int(p, "LIMIT:", s_limit);
#if FEATURE_PIR
    send_kv(p, "MOTION:", pir_motion() ? "1" : "0");
#endif
    if (sensors_light() >= 0) send_int(p, "LIGHT:", sensors_light());
    if (sensors_gas() >= 0) {
        send_int(p, "GAS:", sensors_gas());
        send_kv(p, "GASALARM:", s_gas_alarm ? "1" : "0");
    }
#if FEATURE_SERVO
    send_kv(p, "LOCK:", servo_locked() ? "1" : "0");
#endif
    send_kv(p, "OLED:", oled_present() ? "1" : "0");
    send_kv(p, "FW:", FW_VERSION);
}

static void set_relay(relay_t r, bool on)
{
    relay_set(r, on);
    update_leds();
    refresh_display();
}

/* HM-10 clones may print OK+CONN / OK+LOST on their UART when a phone connects or
 * leaves. Without a newline that text would stick to the next command, so drop it. */
static char *strip_module_noise(char *cmd)
{
    while (str_starts(cmd, "OK+CONN") || str_starts(cmd, "OK+LOST")) {
        cmd += 7;
        while (*cmd == ' ') cmd++;
    }
    return cmd;
}

/* Text that a module or another device prints by itself, never a command. Answering it
 * with ERR could start an endless exchange: with no phone connected, some BLE modules
 * read our lines as AT commands and reply "ERROR", which would earn another ERR. */
static bool is_chatter(port_t from, const char *cmd)
{
    if (str_starts(cmd, "ERR")) return true;            /* never answer an error with an error */
    if (from != PORT_BLE) return false;
    return str_starts(cmd, "OK") || str_starts(cmd, "AT") || cmd[0] == '+';
}

static void handle_command(port_t from, char *raw)
{
    char *cmd = strip_module_noise(str_trim_upper(raw));
    if (*cmd == '\0' || is_chatter(from, cmd)) return;

    int32_t value;
    bool ok = true;
    bool extra = false;   /* not a spec command: ACK only where extras are on */

    if (str_eq(cmd, "LAMP:1"))       set_relay(RELAY_LAMP, true);
    else if (str_eq(cmd, "LAMP:0"))  set_relay(RELAY_LAMP, false);
    else if (str_eq(cmd, "PLUG:1"))  set_relay(RELAY_PLUG, true);
    else if (str_eq(cmd, "PLUG:0"))  set_relay(RELAY_PLUG, false);
    else if (str_starts(cmd, "LIMIT:") && parse_int(cmd + 6, &value)
             && value >= TEMP_LIMIT_MIN && value <= TEMP_LIMIT_MAX) {
        s_limit = value;
        storage_save_limit(value);
        refresh_display();
    }
    else if (str_eq(cmd, "STATUS?")) { /* handled below, after the ACK */ }
    else if (str_eq(cmd, "EXT:1") || str_eq(cmd, "EXT:0")) {
        s_ext[from] = cmd[4] == '1';
        extra = true;
    }
#if FEATURE_SERVO
    else if (str_eq(cmd, "LOCK:1") && !door_is_open()) { servo_set(true);  extra = true; refresh_display(); }
    else if (str_eq(cmd, "LOCK:0"))                     { servo_set(false); extra = true; refresh_display(); }
#endif
    else ok = false;

    if (!ok) {
        send_kv(from, "ERR:", cmd);          /* only the sender hears about its mistake */
        return;
    }

    if (extra) {
        send_kv(TO_EXT, "ACK:", cmd);
        if (!s_ext[from]) send_kv(from, "ACK:", cmd);   /* e.g. the EXT:0 that just turned it off */
        if (str_starts(cmd, "LOCK:")) send_kv(TO_EXT, "LOCK:", servo_locked() ? "1" : "0");
        return;
    }

    send_kv(TO_ALL, "ACK:", cmd);            /* every app sees the change */
    if (str_eq(cmd, "STATUS?")) send_status(from);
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
                handle_command(p, r->buf);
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

/* ---------------------------------------------------------------- extras */

static void report_sensors(void)
{
    int32_t light = sensors_light();
    if (light >= 0 && (light - s_light_sent >= 3 || s_light_sent - light >= 3)) {
        s_light_sent = light;
        send_int(TO_EXT, "LIGHT:", light);
    }
    int32_t gas = sensors_gas();
    if (gas >= 0 && (gas - s_gas_sent >= 2 || s_gas_sent - gas >= 2)) {
        s_gas_sent = gas;
        send_int(TO_EXT, "GAS:", gas);
    }
    bool gas_alarm = sensors_gas_alarm();
    if (gas_alarm != s_gas_alarm) {
        s_gas_alarm = gas_alarm;
        send_kv(TO_EXT, "GASALARM:", gas_alarm ? "1" : "0");
        update_leds();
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
    sensors_init();
    servo_init();                        /* latch starts unlocked */

    bool eeprom_ok = storage_init();
    int32_t stored;
    if (eeprom_ok && storage_load_limit(&stored)) s_limit = stored;

    bool wdt_reset = system_reset_was_watchdog();
    irq_enable_all();
    watchdog_init();
    bool oled = oled_init();

    debug_line("CSE322 home control firmware " FW_VERSION);
    debug_line("Commands: LAMP:0|1 PLUG:0|1 LIMIT:n STATUS?  extras: LOCK:0|1 EXT:0|1");
    debug_line(oled ? "OLED status display found" : "no OLED display found");
    if (wdt_reset) debug_line("previous reset was caused by the watchdog");
    if (!eeprom_ok) debug_line("EEPROM unavailable, limit will not be saved");

    s_temp_tenths = temp_read_now_tenths();
    s_temp_valid = true;
    update_leds();
    refresh_display();

    uint32_t report_ms = millis();
    uint32_t sensor_ms = millis();

    for (;;) {
        watchdog_feed();

        for (port_t p = 0; p < PORT_COUNT; p++) poll_port(p);

        temp_poll();
        if (every_ms(&report_ms, 1000)) {
            int32_t t;
            if (temp_take_average(&t)) s_temp_tenths = t;
            send_temp(TO_ALL);
            evaluate_alarm();
            refresh_display();
        }

        bool open;
        if (door_poll(&open)) {
            send_kv(TO_ALL, "DOOR:", open ? "OPEN" : "CLOSED");
#if BUZZER_DOOR_CHIME
            buzzer_chirp(80);
#endif
            refresh_display();
        }

        uint32_t pressed = buttons_poll();
        if (pressed & BTN_SW1) {
            set_relay(RELAY_LAMP, !relay_get(RELAY_LAMP));
            send_kv(TO_EXT, "LAMP:", relay_get(RELAY_LAMP) ? "1" : "0");
        }
        if (pressed & BTN_SW2) {
            set_relay(RELAY_PLUG, !relay_get(RELAY_PLUG));
            send_kv(TO_EXT, "PLUG:", relay_get(RELAY_PLUG) ? "1" : "0");
        }

        bool motion;
        if (pir_poll(&motion)) {
            send_kv(TO_EXT, "MOTION:", motion ? "1" : "0");
            refresh_display();
        }

        sensors_poll();
        if (every_ms(&sensor_ms, 2000)) report_sensors();

        servo_poll();
        oled_poll();
        buzzer_update(s_alarm, s_gas_alarm);
    }
}
