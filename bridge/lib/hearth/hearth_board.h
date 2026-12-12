// hearth_board.h - the TM4C board's text protocol, without any hardware.
//
// Lines in, state out. The ESP32 glue (src/main.cpp) feeds it the board's UART lines
// and reads back what changed; unit tests feed it strings (pio test -e native).
#pragma once

#include <stddef.h>
#include <stdint.h>

namespace hearth {

// One bit per thing the board reports, for "what changed" and "what have we seen".
// (HF_, not F_: newlib's unistd.h already defines F_LOCK for lockf.)
enum Field : uint16_t {
    HF_LAMP     = 1u << 0,
    HF_PLUG     = 1u << 1,
    HF_DOOR     = 1u << 2,
    HF_TEMP     = 1u << 3,
    HF_ALARM    = 1u << 4,
    HF_LIMIT    = 1u << 5,
    HF_MOTION   = 1u << 6,
    HF_LIGHT    = 1u << 7,
    HF_GAS      = 1u << 8,
    HF_GASALARM = 1u << 9,
    HF_LOCK     = 1u << 10,
    HF_FIRMWARE = 1u << 11,
};

struct State {
    uint16_t seen = 0;          // fields reported at least once since boot
    bool lamp = false;
    bool plug = false;
    bool doorOpen = false;
    bool alarm = false;
    bool motion = false;
    bool gasAlarm = false;
    bool locked = false;
    int16_t tempTenths = 0;     // 24.5 C -> 245
    int16_t limit = 0;
    int8_t light = 0;           // percent
    int8_t gas = 0;             // percent
    char firmware[16] = "";

    bool has(uint16_t fields) const { return (seen & fields) == fields; }
};

// Splits a byte stream into lines. Drops CR, ignores blank lines, and drops an
// overlong line whole rather than passing on a fragment.
class LineFramer {
public:
    static const size_t kMax = 64;
    // Feed one byte; returns true when line() holds a complete line.
    bool push(char c);
    const char *line() const { return buf_; }

private:
    char buf_[kMax + 1] = {};
    size_t len_ = 0;
    bool overflow_ = false;
};

class Board {
public:
    static const uint32_t kAckTimeoutMs = 3000;
    static const uint32_t kSilenceMs = 5000;     // TEMP comes every second
    static const uint32_t kAskEveryMs = 5000;    // while the board is silent
    static const uint32_t kRefreshMs = 120000;   // a full STATUS? now and then, in case it reset

    // Feeds one line from the board. Returns the fields whose value changed.
    uint16_t apply(const char *line, uint32_t nowMs);

    // Records a command sent on HomeKit's behalf, so its ACK, ERR or silence is noticed.
    // Only LAMP:x, PLUG:x, LOCK:x and LIMIT:n are tracked; anything else is ignored.
    void sent(const char *command, uint32_t nowMs);

    // Fields whose last tracked command was refused or never answered. The caller
    // puts HomeKit back to the board's real value for these. Clears the set.
    uint16_t takeReverts(uint32_t nowMs);

    // True when it's time to (re)send "EXT:1" and "STATUS?": at start, every few seconds
    // while the board is silent, and every two minutes otherwise.
    bool wantStatus(uint32_t nowMs);

    bool online(uint32_t nowMs) const;
    const State &state() const { return state_; }

    // Exposed for tests.
    static bool parseTenths(const char *text, int16_t *out);
    static bool parseInt(const char *text, int32_t *out);

private:
    struct Pending {
        char command[12];
        uint32_t sentMs;
        bool active;
    };
    static const int kSlots = 4;     // LAMP, PLUG, LOCK, LIMIT
    static int slotFor(const char *command);
    static uint16_t fieldForSlot(int slot);
    void settle(const char *command, bool refused);

    State state_;
    Pending pending_[kSlots] = {};
    uint16_t reverts_ = 0;
    uint32_t lastHeardMs_ = 0;
    bool heard_ = false;
    uint32_t lastAskMs_ = 0;
    bool asked_ = false;
};

}  // namespace hearth
