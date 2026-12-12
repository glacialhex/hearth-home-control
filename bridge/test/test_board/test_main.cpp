// Native tests for the bridge's protocol core:  pio test -e native
#include <string.h>
#include <unity.h>

#include "hearth_board.h"

using namespace hearth;

void setUp() {}
void tearDown() {}

static void feed(LineFramer &f, const char *bytes, char *out, int *count)
{
    for (const char *p = bytes; *p; p++) {
        if (f.push(*p)) {
            strcpy(out + 64 * (*count), f.line());
            (*count)++;
        }
    }
}

void test_framer_splits_and_cleans_lines()
{
    LineFramer f;
    char lines[4 * 64];
    int n = 0;
    feed(f, "TEMP:24", lines, &n);
    feed(f, ".5\r\n\r\nDOOR:OPEN\nLA", lines, &n);
    TEST_ASSERT_EQUAL(2, n);
    TEST_ASSERT_EQUAL_STRING("TEMP:24.5", lines);
    TEST_ASSERT_EQUAL_STRING("DOOR:OPEN", lines + 64);
}

void test_framer_drops_overlong_lines_whole()
{
    LineFramer f;
    char lines[4 * 64];
    int n = 0;
    char longline[100];
    memset(longline, 'X', 90);
    longline[90] = '\0';
    feed(f, longline, lines, &n);
    feed(f, "\nLAMP:1\n", lines, &n);
    TEST_ASSERT_EQUAL(1, n);
    TEST_ASSERT_EQUAL_STRING("LAMP:1", lines);
}

void test_parses_temperatures_like_the_firmware_prints_them()
{
    int16_t t;
    TEST_ASSERT_TRUE(Board::parseTenths("24.5", &t));  TEST_ASSERT_EQUAL(245, t);
    TEST_ASSERT_TRUE(Board::parseTenths("-3.2", &t));  TEST_ASSERT_EQUAL(-32, t);
    TEST_ASSERT_TRUE(Board::parseTenths("-0.5", &t));  TEST_ASSERT_EQUAL(-5, t);
    TEST_ASSERT_TRUE(Board::parseTenths("25", &t));    TEST_ASSERT_EQUAL(250, t);
    TEST_ASSERT_FALSE(Board::parseTenths("24.55", &t));
    TEST_ASSERT_FALSE(Board::parseTenths("hot", &t));
    TEST_ASSERT_FALSE(Board::parseTenths("", &t));
}

void test_status_reply_fills_the_state_and_reports_changes()
{
    Board b;
    TEST_ASSERT_EQUAL(HF_LAMP, b.apply("LAMP:0", 10));        // first report counts as a change
    TEST_ASSERT_EQUAL(0, b.apply("LAMP:0", 20));             // same value again: no change
    TEST_ASSERT_EQUAL(HF_DOOR, b.apply("DOOR:OPEN", 30));
    TEST_ASSERT_EQUAL(HF_TEMP, b.apply("TEMP:24.5", 40));
    b.apply("LIMIT:30", 50);
    b.apply("MOTION:1", 60);
    b.apply("LIGHT:42", 70);
    b.apply("GAS:7", 80);
    b.apply("GASALARM:0", 90);
    b.apply("LOCK:1", 100);
    TEST_ASSERT_EQUAL(HF_FIRMWARE, b.apply("FW:1.1.0", 110));
    const State &s = b.state();
    TEST_ASSERT_TRUE(s.doorOpen);
    TEST_ASSERT_EQUAL(245, s.tempTenths);
    TEST_ASSERT_EQUAL(30, s.limit);
    TEST_ASSERT_TRUE(s.motion);
    TEST_ASSERT_EQUAL(42, s.light);
    TEST_ASSERT_EQUAL(7, s.gas);
    TEST_ASSERT_TRUE(s.locked);
    TEST_ASSERT_EQUAL_STRING("1.1.0", s.firmware);
    TEST_ASSERT_TRUE(s.has(HF_MOTION | HF_LIGHT | HF_GAS | HF_LOCK));
    TEST_ASSERT_FALSE(s.has(HF_PLUG));
}

void test_ignores_malformed_and_module_lines()
{
    Board b;
    TEST_ASSERT_EQUAL(0, b.apply("LAMP:2", 1));
    TEST_ASSERT_EQUAL(0, b.apply("DOOR:AJAR", 1));
    TEST_ASSERT_EQUAL(0, b.apply("LIGHT:140", 1));
    TEST_ASSERT_EQUAL(0, b.apply("OK+CONN", 1));
    TEST_ASSERT_EQUAL(0, b.apply("hello", 1));
    TEST_ASSERT_EQUAL(0, b.state().seen);
}

void test_ack_confirms_and_reports_changes_from_other_links()
{
    Board b;
    b.apply("LAMP:0", 0);
    b.sent("LAMP:1", 100);
    TEST_ASSERT_EQUAL(HF_LAMP, b.apply("ACK:LAMP:1", 150));
    TEST_ASSERT_TRUE(b.state().lamp);
    TEST_ASSERT_EQUAL(0, b.takeReverts(5000));               // confirmed: nothing to undo
    TEST_ASSERT_EQUAL(HF_PLUG, b.apply("ACK:PLUG:1", 200));   // the phone switched the plug
    TEST_ASSERT_TRUE(b.state().plug);
}

void test_err_asks_for_a_revert()
{
    Board b;
    b.apply("DOOR:OPEN", 0);
    b.apply("LOCK:0", 0);
    b.sent("LOCK:1", 100);
    b.apply("ERR:LOCK:1", 150);
    TEST_ASSERT_EQUAL(HF_LOCK, b.takeReverts(160));
    TEST_ASSERT_EQUAL(0, b.takeReverts(170));                // taken once
    TEST_ASSERT_FALSE(b.state().locked);
}

void test_silence_asks_for_a_revert_after_the_timeout()
{
    Board b;
    b.sent("PLUG:1", 1000);
    TEST_ASSERT_EQUAL(0, b.takeReverts(1000 + Board::kAckTimeoutMs - 1));
    TEST_ASSERT_EQUAL(HF_PLUG, b.takeReverts(1000 + Board::kAckTimeoutMs));
}

void test_a_newer_command_replaces_the_pending_one()
{
    Board b;
    b.sent("LAMP:1", 0);
    b.sent("LAMP:0", 100);
    b.apply("ACK:LAMP:1", 150);                              // the older one's ACK
    TEST_ASSERT_EQUAL(0, b.takeReverts(200));
    b.apply("ACK:LAMP:0", 250);
    TEST_ASSERT_EQUAL(0, b.takeReverts(10000));
}

void test_untracked_commands_are_ignored()
{
    Board b;
    b.sent("STATUS?", 0);
    b.sent("EXT:1", 0);
    TEST_ASSERT_EQUAL(0, b.takeReverts(10000));
}

void test_online_and_status_asks()
{
    Board b;
    TEST_ASSERT_FALSE(b.online(0));
    TEST_ASSERT_TRUE(b.wantStatus(0));                       // at start
    TEST_ASSERT_FALSE(b.wantStatus(1000));                   // just asked
    TEST_ASSERT_TRUE(b.wantStatus(Board::kAskEveryMs));      // still silent: ask again
    b.apply("TEMP:24.5", 6000);
    TEST_ASSERT_TRUE(b.online(6000));
    TEST_ASSERT_FALSE(b.wantStatus(7000));                   // online: no nagging
    TEST_ASSERT_TRUE(b.online(6000 + Board::kSilenceMs - 1));
    TEST_ASSERT_FALSE(b.online(6000 + Board::kSilenceMs));
    TEST_ASSERT_TRUE(b.wantStatus(6000 + Board::kSilenceMs));
    uint32_t asked = 6000 + Board::kSilenceMs;
    b.apply("TEMP:24.5", asked + Board::kRefreshMs - 1000);  // online the whole time
    TEST_ASSERT_FALSE(b.wantStatus(asked + Board::kRefreshMs - 1));
    TEST_ASSERT_TRUE(b.wantStatus(asked + Board::kRefreshMs)); // periodic refresh
}

int main()
{
    UNITY_BEGIN();
    RUN_TEST(test_framer_splits_and_cleans_lines);
    RUN_TEST(test_framer_drops_overlong_lines_whole);
    RUN_TEST(test_parses_temperatures_like_the_firmware_prints_them);
    RUN_TEST(test_status_reply_fills_the_state_and_reports_changes);
    RUN_TEST(test_ignores_malformed_and_module_lines);
    RUN_TEST(test_ack_confirms_and_reports_changes_from_other_links);
    RUN_TEST(test_err_asks_for_a_revert);
    RUN_TEST(test_silence_asks_for_a_revert_after_the_timeout);
    RUN_TEST(test_a_newer_command_replaces_the_pending_one);
    RUN_TEST(test_untracked_commands_are_ignored);
    RUN_TEST(test_online_and_status_asks);
    return UNITY_END();
}
