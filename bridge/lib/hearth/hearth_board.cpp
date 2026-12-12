#include "hearth_board.h"

#include <string.h>

namespace hearth {

namespace {

bool startsWith(const char *s, const char *prefix)
{
    return strncmp(s, prefix, strlen(prefix)) == 0;
}

// "1" -> true, "0" -> false, anything else -> no value.
bool parseBit(const char *text, bool *out)
{
    if ((text[0] == '0' || text[0] == '1') && text[1] == '\0') {
        *out = text[0] == '1';
        return true;
    }
    return false;
}

template <typename T>
uint16_t set(T &field, T value, uint16_t bit, State &state)
{
    bool first = !(state.seen & bit);
    state.seen |= bit;
    if (!first && field == value) return 0;
    field = value;
    return bit;
}

}  // namespace

// ---------------------------------------------------------------- LineFramer

bool LineFramer::push(char c)
{
    if (c == '\r') return false;
    if (c == '\n') {
        bool ready = !overflow_ && len_ > 0;
        buf_[ready ? len_ : 0] = '\0';
        len_ = 0;
        overflow_ = false;
        return ready;
    }
    if (len_ >= kMax) {
        overflow_ = true;
        return false;
    }
    buf_[len_++] = c;
    return false;
}

// ---------------------------------------------------------------- parsing

bool Board::parseInt(const char *text, int32_t *out)
{
    const char *p = text;
    bool negative = false;
    if (*p == '-') { negative = true; p++; }
    if (*p == '\0') return false;
    int32_t value = 0;
    for (; *p; p++) {
        if (*p < '0' || *p > '9') return false;
        value = value * 10 + (*p - '0');
        if (value > 100000) return false;
    }
    *out = negative ? -value : value;
    return true;
}

// "24.5" -> 245, "-3.2" -> -32, "25" -> 250. One decimal at most, like the firmware.
bool Board::parseTenths(const char *text, int16_t *out)
{
    char whole[8];
    const char *dot = strchr(text, '.');
    size_t n = dot ? (size_t)(dot - text) : strlen(text);
    if (n == 0 || n >= sizeof whole) return false;
    memcpy(whole, text, n);
    whole[n] = '\0';
    int32_t w;
    if (!parseInt(whole, &w) || w < -999 || w > 999) return false;
    int32_t tenth = 0;
    if (dot) {
        if (dot[1] < '0' || dot[1] > '9' || dot[2] != '\0') return false;
        tenth = dot[1] - '0';
    }
    bool negative = text[0] == '-';
    *out = (int16_t)(w * 10 + (negative ? -tenth : tenth));
    return true;
}

// ---------------------------------------------------------------- Board

uint16_t Board::apply(const char *line, uint32_t nowMs)
{
    lastHeardMs_ = nowMs;
    heard_ = true;

    const char *colon = strchr(line, ':');
    if (!colon || colon == line) return 0;
    const char *value = colon + 1;
    size_t keyLen = (size_t)(colon - line);
    char key[10];
    if (keyLen >= sizeof key) return 0;
    memcpy(key, line, keyLen);
    key[keyLen] = '\0';

    bool bit;
    int32_t number;
    int16_t tenths;
    State &s = state_;

    if (strcmp(key, "ACK") == 0) {
        // ACKs go to every link, so one can also report a change made from the phone.
        uint16_t changed = 0;
        if (startsWith(value, "LAMP:") && parseBit(value + 5, &bit)) changed = set(s.lamp, bit, HF_LAMP, s);
        else if (startsWith(value, "PLUG:") && parseBit(value + 5, &bit)) changed = set(s.plug, bit, HF_PLUG, s);
        else if (startsWith(value, "LOCK:") && parseBit(value + 5, &bit)) changed = set(s.locked, bit, HF_LOCK, s);
        else if (startsWith(value, "LIMIT:") && parseInt(value + 6, &number)) changed = set(s.limit, (int16_t)number, HF_LIMIT, s);
        settle(value, false);
        return changed;
    }
    if (strcmp(key, "ERR") == 0) {
        settle(value, true);
        return 0;
    }
    if (strcmp(key, "TEMP") == 0) return parseTenths(value, &tenths) ? set(s.tempTenths, tenths, HF_TEMP, s) : 0;
    if (strcmp(key, "DOOR") == 0) {
        if (strcmp(value, "OPEN") == 0) return set(s.doorOpen, true, HF_DOOR, s);
        if (strcmp(value, "CLOSED") == 0) return set(s.doorOpen, false, HF_DOOR, s);
        return 0;
    }
    if (strcmp(key, "LAMP") == 0) return parseBit(value, &bit) ? set(s.lamp, bit, HF_LAMP, s) : 0;
    if (strcmp(key, "PLUG") == 0) return parseBit(value, &bit) ? set(s.plug, bit, HF_PLUG, s) : 0;
    if (strcmp(key, "ALARM") == 0) return parseBit(value, &bit) ? set(s.alarm, bit, HF_ALARM, s) : 0;
    if (strcmp(key, "MOTION") == 0) return parseBit(value, &bit) ? set(s.motion, bit, HF_MOTION, s) : 0;
    if (strcmp(key, "GASALARM") == 0) return parseBit(value, &bit) ? set(s.gasAlarm, bit, HF_GASALARM, s) : 0;
    if (strcmp(key, "LOCK") == 0) return parseBit(value, &bit) ? set(s.locked, bit, HF_LOCK, s) : 0;
    if (strcmp(key, "LIMIT") == 0) return parseInt(value, &number) ? set(s.limit, (int16_t)number, HF_LIMIT, s) : 0;
    if (strcmp(key, "LIGHT") == 0) {
        if (!parseInt(value, &number) || number < 0 || number > 100) return 0;
        return set(s.light, (int8_t)number, HF_LIGHT, s);
    }
    if (strcmp(key, "GAS") == 0) {
        if (!parseInt(value, &number) || number < 0 || number > 100) return 0;
        return set(s.gas, (int8_t)number, HF_GAS, s);
    }
    if (strcmp(key, "FW") == 0) {
        if (*value == '\0' || strcmp(value, s.firmware) == 0) {
            s.seen |= HF_FIRMWARE;
            return 0;
        }
        strncpy(s.firmware, value, sizeof s.firmware - 1);
        s.firmware[sizeof s.firmware - 1] = '\0';
        s.seen |= HF_FIRMWARE;
        return HF_FIRMWARE;
    }
    return 0;
}

int Board::slotFor(const char *command)
{
    if (startsWith(command, "LAMP:")) return 0;
    if (startsWith(command, "PLUG:")) return 1;
    if (startsWith(command, "LOCK:")) return 2;
    if (startsWith(command, "LIMIT:")) return 3;
    return -1;
}

uint16_t Board::fieldForSlot(int slot)
{
    static const uint16_t fields[kSlots] = {HF_LAMP, HF_PLUG, HF_LOCK, HF_LIMIT};
    return fields[slot];
}

void Board::sent(const char *command, uint32_t nowMs)
{
    int slot = slotFor(command);
    if (slot < 0 || strlen(command) >= sizeof pending_[0].command) return;
    // A newer command for the same setting replaces the older one.
    strcpy(pending_[slot].command, command);
    pending_[slot].sentMs = nowMs;
    pending_[slot].active = true;
}

void Board::settle(const char *command, bool refused)
{
    int slot = slotFor(command);
    if (slot < 0) return;
    Pending &p = pending_[slot];
    if (!p.active || strcmp(p.command, command) != 0) return;
    p.active = false;
    if (refused) reverts_ |= fieldForSlot(slot);
}

uint16_t Board::takeReverts(uint32_t nowMs)
{
    for (int slot = 0; slot < kSlots; slot++) {
        Pending &p = pending_[slot];
        if (p.active && nowMs - p.sentMs >= kAckTimeoutMs) {
            p.active = false;
            reverts_ |= fieldForSlot(slot);
        }
    }
    uint16_t out = reverts_;
    reverts_ = 0;
    return out;
}

bool Board::online(uint32_t nowMs) const
{
    return heard_ && nowMs - lastHeardMs_ < kSilenceMs;
}

bool Board::wantStatus(uint32_t nowMs)
{
    bool due;
    if (!asked_) due = true;                                     // at start
    else if (!online(nowMs)) due = nowMs - lastAskMs_ >= kAskEveryMs;   // silent: keep asking
    else due = nowMs - lastAskMs_ >= kRefreshMs;                 // fine: refresh now and then
    if (due) {
        asked_ = true;
        lastAskMs_ = nowMs;
    }
    return due;
}

}  // namespace hearth
