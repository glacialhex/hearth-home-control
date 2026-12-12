// Hearth bridge: ESP32 firmware.
//
// The ESP32 takes the HM-10's place on the TM4C's BLE UART (UART5: PE4 receives, PE5
// sends, 9600 baud) and does two jobs at once:
//
//   * Apple Home. It reads the board itself and shows the lamp, plug, door, temperature
//     and any extra sensors as HomeKit accessories over Wi-Fi (HomeSpan). Changes made
//     in Home, by Siri or by an automation become board commands.
//   * The Hearth app. It advertises the Nordic UART Service, so the app still connects
//     over Bluetooth: every board line goes to the phone, every phone line to the board.
//
// Two tasks share the work. A small relay task owns the board's UART: it passes lines
// between the board and the phone, and queues each board line for the main loop. The
// main loop runs HomeSpan and turns those lines into HomeKit values. HomeSpan blocks its
// loop while you type W in the serial monitor or use its setup access point; the relay
// keeps the phone link working through that.
//
// No Wi-Fi password is compiled in: type W in the serial monitor (115200 baud), or start
// HomeSpan's setup access point with the BOOT button. HomeSpan ships with a published
// default setup code, 466-37-726, so set your own with S before pairing. See README.md.

#include <Arduino.h>
#include <HomeSpan.h>
#include <Preferences.h>
#include <freertos/queue.h>
#include <freertos/semphr.h>

#include "hearth_board.h"

#ifndef BRIDGE_NO_BLE
#include <NimBLEDevice.h>
#include <freertos/stream_buffer.h>
#endif

using namespace hearth;

namespace {

const char *const kName = "Hearth Bridge";
const uint8_t kControlPin = 0;   // the BOOT button on both DevKits

// Fixed accessory IDs, so Home keeps rooms, names and automations across restarts.
enum : uint32_t {
    AID_BRIDGE = 1,
    AID_LAMP,
    AID_PLUG,
    AID_DOOR,
    AID_TEMPERATURE,
    AID_MOTION,
    AID_LIGHT,
    AID_GAS,
    AID_LATCH,
};

// The sensors a board may or may not have. Each gets its accessory the first time the
// board reports it, and keeps it from then on (remembered in flash), like the Homebridge
// plugin does. Gas uses the alarm bit for both GAS and GASALARM.
const uint16_t kExtras = HF_MOTION | HF_LIGHT | HF_GASALARM | HF_LOCK;

Board board;                    // main loop only
HardwareSerial boardUart(1);    // read by the relay task, written by both (see toBoard)
SemaphoreHandle_t boardTx;
QueueHandle_t boardLines;       // relay task -> main loop
Preferences prefs;
uint16_t extrasAdded = 0;
bool wasOnline = false;

struct BoardLine {
    char text[LineFramer::kMax + 1];
};

// Writes whole lines, so the phone's commands and the bridge's never interleave.
void toBoard(const char *text)
{
    xSemaphoreTake(boardTx, portMAX_DELAY);
    boardUart.write(reinterpret_cast<const uint8_t *>(text), strlen(text));
    xSemaphoreGive(boardTx);
}

void toBoardLine(const char *line)
{
    char buf[LineFramer::kMax + 2];
    snprintf(buf, sizeof buf, "%s\n", line);
    toBoard(buf);
}

// ---------------------------------------------------------------- board commands

// Sends a command for a HomeKit change. Returning false makes Home show "No Response"
// at once; returning true keeps Home's new value until the board's ACK, ERR or silence
// says otherwise (see takeReverts below).
boolean command(const char *line)
{
    uint32_t now = millis();
    if (!board.online(now)) {
        LOG0("Hearth: the board isn't answering, %s not sent\n", line);
        return false;
    }
    toBoardLine(line);
    board.sent(line, now);
    LOG1("Hearth: -> %s\n", line);
    return true;
}

// ---------------------------------------------------------------- accessories

void information(const char *name)
{
    new Service::AccessoryInformation();
    new Characteristic::Identify();
    new Characteristic::Name(name);
}

struct Lamp : Service::LightBulb {
    SpanCharacteristic *on;
    Lamp() { on = new Characteristic::On(); }
    boolean update() override { return command(on->getNewVal() ? "LAMP:1" : "LAMP:0"); }
};

struct Plug : Service::Outlet {
    SpanCharacteristic *on, *inUse;
    Plug()
    {
        on = new Characteristic::On();
        inUse = new Characteristic::OutletInUse();   // the relay's state, like the plugin
    }
    boolean update() override { return command(on->getNewVal() ? "PLUG:1" : "PLUG:0"); }
};

struct Door : Service::ContactSensor {
    SpanCharacteristic *state, *fault;
    Door()
    {
        state = new Characteristic::ContactSensorState(0);   // 0 closed, 1 open
        fault = new Characteristic::StatusFault(1);          // until the board is heard
    }
};

struct Temperature : Service::TemperatureSensor {
    SpanCharacteristic *celsius, *fault;
    Temperature()
    {
        celsius = (new Characteristic::CurrentTemperature(20))->setRange(-40, 125);
        fault = new Characteristic::StatusFault(1);
    }
};

struct Motion : Service::MotionSensor {
    SpanCharacteristic *detected, *fault;
    Motion()
    {
        detected = new Characteristic::MotionDetected(0);
        fault = new Characteristic::StatusFault(1);
    }
};

struct Light : Service::LightSensor {
    SpanCharacteristic *lux, *fault;
    Light()
    {
        lux = new Characteristic::CurrentAmbientLightLevel(1);
        fault = new Characteristic::StatusFault(1);
    }
};

struct Gas : Service::SmokeSensor {
    SpanCharacteristic *detected, *fault;
    Gas()
    {
        detected = new Characteristic::SmokeDetected(0);
        fault = new Characteristic::StatusFault(1);
    }
};

struct Latch : Service::LockMechanism {
    SpanCharacteristic *current, *target;
    Latch()
    {
        current = new Characteristic::LockCurrentState(3);   // unknown until the board says
        target = new Characteristic::LockTargetState(0);
    }
    // The board refuses to lock while the door is open; that ERR puts the target back.
    boolean update() override { return command(target->getNewVal() ? "LOCK:1" : "LOCK:0"); }
};

Lamp *lamp;
Plug *plug;
Door *door;
Temperature *temperature;
Motion *motion;
Light *light;
Gas *gas;
Latch *latch;

void addBridge()
{
    new SpanAccessory(AID_BRIDGE);
    new Service::AccessoryInformation();
    new Characteristic::Identify();
    new Characteristic::Name(kName);
    new Characteristic::Manufacturer("Hearth");
    new Characteristic::Model("ESP32 bridge");
    new Characteristic::FirmwareRevision(BRIDGE_VERSION);
}

void addExtra(uint16_t field)
{
    switch (field) {
    case HF_MOTION:
        new SpanAccessory(AID_MOTION);
        information("Motion");
        motion = new Motion();
        break;
    case HF_LIGHT:
        new SpanAccessory(AID_LIGHT);
        information("Light Level");
        light = new Light();
        break;
    case HF_GASALARM:
        new SpanAccessory(AID_GAS);
        information("Gas");
        gas = new Gas();
        break;
    case HF_LOCK:
        new SpanAccessory(AID_LATCH);
        information("Door Latch");
        latch = new Latch();
        break;
    }
}

// ---------------------------------------------------------------- board state -> Home

template <typename T>
void put(SpanCharacteristic *c, T value)
{
    if (c && c->getVal<T>() != value) c->setVal(value);
}

// Shows the board's value for each field in `fields` (ignoring fields never reported).
void show(uint16_t fields)
{
    const State &s = board.state();
    fields &= s.seen | (s.has(HF_GAS) ? HF_GASALARM : 0);
    if (fields & HF_LAMP) put(lamp->on, (int)s.lamp);
    if (fields & HF_PLUG) {
        put(plug->on, (int)s.plug);
        put(plug->inUse, (int)s.plug);
    }
    if (fields & HF_DOOR) put(door->state, s.doorOpen ? 1 : 0);
    if (fields & HF_TEMP) put(temperature->celsius, s.tempTenths / 10.0f);
    if (motion && (fields & HF_MOTION)) put(motion->detected, (int)s.motion);
    if (light && (fields & HF_LIGHT)) put(light->lux, s.light > 0 ? s.light * 10.0f : 0.0001f);
    if (gas && (fields & HF_GASALARM)) put(gas->detected, (int)s.gasAlarm);
    if (latch && (fields & HF_LOCK)) {
        put(latch->current, (int)s.locked);
        put(latch->target, (int)s.locked);
    }
}

// While the board is silent the sensors say "fault" and the latch "unknown", rather than
// showing old values as if they were current.
void showOnline(bool online)
{
    int fault = online ? 0 : 1;
    put(door->fault, fault);
    put(temperature->fault, fault);
    if (motion) put(motion->fault, fault);
    if (light) put(light->fault, fault);
    if (gas) put(gas->fault, fault);
    if (online) show(0xFFFF);
    else if (latch) put(latch->current, 3);
}

// Adds accessories for sensors reported for the first time.
void addNewExtras()
{
    uint16_t seen = board.state().seen;
    if (seen & HF_GAS) seen |= HF_GASALARM;
    uint16_t added = seen & kExtras & ~extrasAdded;
    if (!added) return;
    for (uint16_t bit = 1; bit; bit <<= 1) {
        if (added & bit) addExtra(bit);
    }
    extrasAdded |= added;
    prefs.putUShort("extras", extrasAdded);
    homeSpan.updateDatabase();
    showOnline(board.online(millis()));
    LOG0("Hearth: added sensors to Home (0x%03x)\n", added);
}

// ---------------------------------------------------------------- phone link (BLE)

#ifndef BRIDGE_NO_BLE

const char *const kNusService = "6E400001-B5A3-F393-E0A9-E50E24DCCA9E";
const char *const kNusWrite = "6E400002-B5A3-F393-E0A9-E50E24DCCA9E";   // phone -> bridge
const char *const kNusNotify = "6E400003-B5A3-F393-E0A9-E50E24DCCA9E";  // bridge -> phone

NimBLEServer *server;
NimBLECharacteristic *toPhoneChar;
StreamBufferHandle_t phoneBytes;   // NimBLE task -> relay task
volatile bool phoneLeft = false;

struct PhoneWrites : NimBLECharacteristicCallbacks {
    void onWrite(NimBLECharacteristic *c, NimBLEConnInfo &) override
    {
        NimBLEAttValue value = c->getValue();
        xStreamBufferSend(phoneBytes, value.data(), value.length(), 0);
    }
};

struct PhoneConnections : NimBLEServerCallbacks {
    void onConnect(NimBLEServer *, NimBLEConnInfo &info) override
    {
        LOG0("Hearth: phone connected (%s)\n", info.getAddress().toString().c_str());
    }
    void onDisconnect(NimBLEServer *, NimBLEConnInfo &, int reason) override
    {
        phoneLeft = true;
        LOG0("Hearth: phone disconnected (reason %d)\n", reason);
    }
};

void toPhone(const char *line)
{
    if (!server || server->getConnectedCount() == 0) return;
    char buf[LineFramer::kMax + 2];
    size_t n = snprintf(buf, sizeof buf, "%s\n", line);
    // 20 bytes fits the smallest BLE packet; the app reassembles lines.
    for (size_t at = 0; at < n; at += 20) {
        size_t chunk = n - at < 20 ? n - at : 20;
        toPhoneChar->notify(reinterpret_cast<const uint8_t *>(buf + at), chunk);
    }
}

void fromPhoneLine(const char *line)
{
    // The bridge relies on the extra lines, so it keeps them on for this link.
    if (strcmp(line, "EXT:0") == 0) {
        toPhone("ACK:EXT:0");
        return;
    }
    toBoardLine(line);
}

void startPhoneLink()
{
    phoneBytes = xStreamBufferCreate(512, 1);
    NimBLEDevice::init(kName);
    server = NimBLEDevice::createServer();
    server->setCallbacks(new PhoneConnections());
    server->advertiseOnDisconnect(true);
    NimBLEService *nus = server->createService(kNusService);
    toPhoneChar = nus->createCharacteristic(kNusNotify, NIMBLE_PROPERTY::NOTIFY);
    NimBLECharacteristic *writes =
        nus->createCharacteristic(kNusWrite, NIMBLE_PROPERTY::WRITE | NIMBLE_PROPERTY::WRITE_NR);
    writes->setCallbacks(new PhoneWrites());

    // The 128-bit UUID fills most of the advertisement, so the name goes in the scan reply.
    NimBLEAdvertisementData advert, reply;
    advert.setFlags(BLE_HS_ADV_F_DISC_GEN | BLE_HS_ADV_F_BREDR_UNSUP);
    advert.setCompleteServices(NimBLEUUID(kNusService));
    reply.setName(kName);
    NimBLEAdvertising *advertising = NimBLEDevice::getAdvertising();
    advertising->setAdvertisementData(advert);
    advertising->setScanResponseData(reply);
    advertising->enableScanResponse(true);
    advertising->start();
}

// Called by the relay task. Waits up to `wait` for the phone's bytes.
void relayPhone(LineFramer &fromPhone, TickType_t wait)
{
    if (phoneLeft) {
        phoneLeft = false;
        fromPhone = LineFramer();
    }
    char buf[64];
    size_t n;
    while ((n = xStreamBufferReceive(phoneBytes, buf, sizeof buf, wait)) > 0) {
        wait = 0;
        for (size_t i = 0; i < n; i++) {
            if (fromPhone.push(buf[i])) fromPhoneLine(fromPhone.line());
        }
    }
}

#else

void toPhone(const char *) {}
void startPhoneLink() {}
void relayPhone(LineFramer &, TickType_t wait) { vTaskDelay(wait); }

#endif

// ---------------------------------------------------------------- relay task

// Owns the UART's receive side. At 9600 baud a byte takes about 1 ms and the UART driver
// buffers 256, so waking every few milliseconds loses nothing.
void relayTask(void *)
{
    LineFramer fromBoard, fromPhone;
    BoardLine item;
    for (;;) {
        while (boardUart.available()) {
            if (!fromBoard.push((char)boardUart.read())) continue;
            toPhone(fromBoard.line());
            strcpy(item.text, fromBoard.line());
            // If the main loop is held up (setup in progress), drop rather than block the phone.
            xQueueSend(boardLines, &item, 0);
        }
        relayPhone(fromPhone, pdMS_TO_TICKS(5));
    }
}

// ---------------------------------------------------------------- serial command

void printState(const char *)
{
    const State &s = board.state();
    uint32_t now = millis();
    Serial.printf("\nHearth bridge %s, board %s, firmware %s\n", BRIDGE_VERSION,
                  board.online(now) ? "online" : "not answering", s.firmware[0] ? s.firmware : "unknown");
    if (!s.seen) {
        Serial.printf("  Nothing heard yet. Check the wiring: GPIO%d <- PE5, GPIO%d -> PE4, GND - GND.\n\n",
                      BOARD_RX_PIN, BOARD_TX_PIN);
        return;
    }
    Serial.printf("  lamp %s, plug %s, door %s, %d.%d C (limit %d, alarm %s)\n", s.lamp ? "on" : "off",
                  s.plug ? "on" : "off", s.doorOpen ? "open" : "closed", s.tempTenths / 10,
                  abs(s.tempTenths % 10), s.limit, s.alarm ? "on" : "off");
    if (s.has(HF_MOTION)) Serial.printf("  motion %s\n", s.motion ? "yes" : "no");
    if (s.has(HF_LIGHT)) Serial.printf("  light %d%%\n", s.light);
    if (s.has(HF_GAS)) Serial.printf("  gas %d%%%s\n", s.gas, s.gasAlarm ? ", ALARM" : "");
    if (s.has(HF_LOCK)) Serial.printf("  latch %s\n", s.locked ? "locked" : "unlocked");
#ifndef BRIDGE_NO_BLE
    Serial.printf("  phones connected: %d\n", server ? server->getConnectedCount() : 0);
#endif
    Serial.printf("\n");
}

}  // namespace

// ---------------------------------------------------------------- Arduino

void setup()
{
    Serial.begin(115200);
    boardUart.begin(9600, SERIAL_8N1, BOARD_RX_PIN, BOARD_TX_PIN);
    boardTx = xSemaphoreCreateMutex();
    boardLines = xQueueCreate(48, sizeof(BoardLine));
    prefs.begin("hearth");
    extrasAdded = prefs.getUShort("extras", 0) & kExtras;

    homeSpan.setControlPin(kControlPin);
#if defined(STATUS_LED_PIN)
    homeSpan.setStatusPin(STATUS_LED_PIN);
#elif defined(STATUS_PIXEL_PIN)
    homeSpan.setStatusPixel(STATUS_PIXEL_PIN);
#endif
    homeSpan.setSketchVersion(BRIDGE_VERSION);
    homeSpan.begin(Category::Bridges, kName, "Hearth", "Hearth Bridge");

    addBridge();
    new SpanAccessory(AID_LAMP);
    information("Lamp");
    lamp = new Lamp();
    new SpanAccessory(AID_PLUG);
    information("Plug");
    plug = new Plug();
    new SpanAccessory(AID_DOOR);
    information("Door");
    door = new Door();
    new SpanAccessory(AID_TEMPERATURE);
    information("Temperature");
    temperature = new Temperature();
    for (uint16_t bit = 1; bit; bit <<= 1) {
        if (extrasAdded & bit) addExtra(bit);
    }

    new SpanUserCommand('h', "- show what the Hearth board reports", printState);

    startPhoneLink();
    xTaskCreate(relayTask, "hearth-relay", 4096, nullptr, 2, nullptr);
}

void loop()
{
    uint32_t now = millis();

    BoardLine item;
    while (xQueueReceive(boardLines, &item, 0) == pdTRUE) {
        uint16_t changed = board.apply(item.text, now);
        if (changed) show(changed);
    }

    // A bare newline ends any half-sent line on the board; EXT:1 keeps the extras on.
    if (board.wantStatus(now)) toBoard("\nEXT:1\nSTATUS?\n");

    uint16_t reverts = board.takeReverts(now);
    if (reverts) show(reverts);

    bool online = board.online(now);
    if (online != wasOnline) {
        wasOnline = online;
        showOnline(online);
        LOG0("Hearth: board %s\n", online ? "online" : "not answering");
    }

    addNewExtras();
    homeSpan.poll();
}
