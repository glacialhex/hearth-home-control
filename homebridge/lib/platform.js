'use strict';

const { HearthBoard } = require('./board');
const { commands } = require('./protocol');

const PLUGIN_NAME = 'homebridge-hearth';
const PLATFORM_NAME = 'HearthBoard';

// One Home accessory per thing on the board, so each gets its own tile and room.
// The four from the course spec always exist; the extras appear once the board
// reports them (and stay cached after that).
const KINDS = {
  lamp: { label: 'Lamp', always: true },
  plug: { label: 'Plug', always: true },
  door: { label: 'Door', always: true, stateKey: 'doorOpen' },
  temperature: { label: 'Temperature', always: true },
  motion: { label: 'Motion', stateKey: 'motion' },
  light: { label: 'Light Level', stateKey: 'light' },
  gas: { label: 'Gas', stateKey: 'gasAlarm' },
  lock: { label: 'Door Latch', stateKey: 'lock' },
};

class HearthPlatform {
  constructor(log, config, api) {
    this.log = log;
    this.config = config || {};
    this.api = api;
    this.hap = api.hap;
    this.name = this.config.name || 'Hearth';
    this.cached = new Map();      // UUID -> PlatformAccessory restored by Homebridge
    this.kinds = new Map();       // kind -> { accessory, service, refresh() }

    this.board = new HearthBoard({
      path: this.config.port && this.config.port !== 'auto' ? this.config.port : null,
      baudRate: this.config.baudRate || 115200,
      log,
    });
    this.board.on('change', (key) => this.boardChanged(key));
    this.board.on('online', () => this.refreshAll());
    this.board.on('offline', () => this.markAllOffline());

    api.on('didFinishLaunching', () => {
      for (const [kind, info] of Object.entries(KINDS)) {
        if (info.always || this.cached.has(this.uuid(kind))) this.ensure(kind);
      }
      this.board.start();
    });
    api.on('shutdown', () => this.board.stop());
  }

  /** Homebridge hands back accessories from its cache before didFinishLaunching. */
  configureAccessory(accessory) {
    this.cached.set(accessory.UUID, accessory);
  }

  uuid(kind) {
    return this.hap.uuid.generate(`${PLUGIN_NAME}:${kind}`);
  }

  // --- accessories -----------------------------------------------------------

  ensure(kind) {
    if (this.kinds.has(kind)) return this.kinds.get(kind);
    const { Service, Characteristic } = this.hap;
    const uuid = this.uuid(kind);
    const displayName = `${this.name} ${KINDS[kind].label}`;
    let accessory = this.cached.get(uuid);
    const isNew = !accessory;
    if (isNew) accessory = new this.api.platformAccessory(displayName, uuid);

    accessory.getService(Service.AccessoryInformation)
      .setCharacteristic(Characteristic.Manufacturer, 'Hearth')
      .setCharacteristic(Characteristic.Model, 'TM4C123 home controller')
      .setCharacteristic(Characteristic.SerialNumber, `hearth-${kind}`);

    const entry = { accessory, ...this[`setup_${kind}`](accessory) };
    this.kinds.set(kind, entry);
    if (isNew) {
      this.api.registerPlatformAccessories(PLUGIN_NAME, PLATFORM_NAME, [accessory]);
      this.log.info(`Added ${displayName}`);
    }
    if (this.board.online) entry.refresh();
    return entry;
  }

  setup_lamp(accessory) {
    const { Service, Characteristic } = this.hap;
    const service = accessory.getService(Service.Lightbulb) || accessory.addService(Service.Lightbulb, accessory.displayName);
    service.getCharacteristic(Characteristic.On)
      .onGet(() => this.read('lamp', false))
      .onSet((on) => this.command(commands.lamp(on)));
    return { service, refresh: () => service.updateCharacteristic(Characteristic.On, !!this.board.state.lamp) };
  }

  setup_plug(accessory) {
    const { Service, Characteristic } = this.hap;
    const service = accessory.getService(Service.Outlet) || accessory.addService(Service.Outlet, accessory.displayName);
    service.getCharacteristic(Characteristic.On)
      .onGet(() => this.read('plug', false))
      .onSet((on) => this.command(commands.plug(on)));
    // The board can't sense a load, so "in use" just follows the relay.
    service.getCharacteristic(Characteristic.OutletInUse).onGet(() => this.read('plug', false));
    return {
      service,
      refresh: () => {
        service.updateCharacteristic(Characteristic.On, !!this.board.state.plug);
        service.updateCharacteristic(Characteristic.OutletInUse, !!this.board.state.plug);
      },
    };
  }

  setup_door(accessory) {
    const { Service, Characteristic } = this.hap;
    const { CONTACT_DETECTED, CONTACT_NOT_DETECTED } = Characteristic.ContactSensorState;
    const service = accessory.getService(Service.ContactSensor) || accessory.addService(Service.ContactSensor, accessory.displayName);
    const value = () => (this.board.state.doorOpen ? CONTACT_NOT_DETECTED : CONTACT_DETECTED);
    service.getCharacteristic(Characteristic.ContactSensorState).onGet(() => this.require('doorOpen', value));
    return { service, refresh: () => service.updateCharacteristic(Characteristic.ContactSensorState, value()) };
  }

  setup_temperature(accessory) {
    const { Service, Characteristic } = this.hap;
    const service = accessory.getService(Service.TemperatureSensor) || accessory.addService(Service.TemperatureSensor, accessory.displayName);
    service.getCharacteristic(Characteristic.CurrentTemperature)
      .setProps({ minValue: -40, maxValue: 125, minStep: 0.1 })
      .onGet(() => this.require('temperature', () => this.board.state.temperature));
    return {
      service,
      refresh: () => {
        if (this.board.state.temperature !== undefined) {
          service.updateCharacteristic(Characteristic.CurrentTemperature, this.board.state.temperature);
        }
      },
    };
  }

  setup_motion(accessory) {
    const { Service, Characteristic } = this.hap;
    const service = accessory.getService(Service.MotionSensor) || accessory.addService(Service.MotionSensor, accessory.displayName);
    service.getCharacteristic(Characteristic.MotionDetected).onGet(() => this.read('motion', false));
    return { service, refresh: () => service.updateCharacteristic(Characteristic.MotionDetected, !!this.board.state.motion) };
  }

  setup_light(accessory) {
    const { Service, Characteristic } = this.hap;
    const service = accessory.getService(Service.LightSensor) || accessory.addService(Service.LightSensor, accessory.displayName);
    // The LDR gives 0-100 %, not lux. Map it onto 0-1000 lux so Home's automations
    // ("when it gets dark") have a sensible scale; HomeKit's floor is 0.0001 lux.
    const lux = () => Math.max(0.0001, (this.board.state.light || 0) * 10);
    service.getCharacteristic(Characteristic.CurrentAmbientLightLevel).onGet(() => this.require('light', lux));
    return { service, refresh: () => service.updateCharacteristic(Characteristic.CurrentAmbientLightLevel, lux()) };
  }

  setup_gas(accessory) {
    const { Service, Characteristic } = this.hap;
    const { SMOKE_DETECTED, SMOKE_NOT_DETECTED } = Characteristic.SmokeDetected;
    // The MQ-2 reacts to smoke and to LPG/methane; Home's smoke alert is the closest fit.
    const service = accessory.getService(Service.SmokeSensor) || accessory.addService(Service.SmokeSensor, accessory.displayName);
    const value = () => (this.board.state.gasAlarm ? SMOKE_DETECTED : SMOKE_NOT_DETECTED);
    service.getCharacteristic(Characteristic.SmokeDetected).onGet(() => this.require('gasAlarm', value));
    return { service, refresh: () => service.updateCharacteristic(Characteristic.SmokeDetected, value()) };
  }

  setup_lock(accessory) {
    const { Service, Characteristic } = this.hap;
    const Current = Characteristic.LockCurrentState;
    const Target = Characteristic.LockTargetState;
    const service = accessory.getService(Service.LockMechanism) || accessory.addService(Service.LockMechanism, accessory.displayName);
    const current = () => (this.board.state.lock ? Current.SECURED : Current.UNSECURED);
    const target = () => (this.board.state.lock ? Target.SECURED : Target.UNSECURED);
    service.getCharacteristic(Current).onGet(() => this.require('lock', current));
    service.getCharacteristic(Target)
      .onGet(() => this.require('lock', target))
      .onSet(async (value) => {
        try {
          await this.command(commands.lock(value === Target.SECURED));
        } finally {
          // On refusal (door open) snap the target back so Home doesn't sit on "Locking...".
          setImmediate(() => service.updateCharacteristic(Target, target()));
        }
      });
    return {
      service,
      refresh: () => {
        service.updateCharacteristic(Current, current());
        service.updateCharacteristic(Target, target());
      },
    };
  }

  // --- glue ------------------------------------------------------------------

  /** A characteristic read: the last value, or "No Response" while the board is away. */
  read(key, fallback) {
    if (!this.board.online) throw this.noResponse();
    const value = this.board.state[key];
    return value === undefined ? fallback : value;
  }

  require(key, compute) {
    if (!this.board.online || this.board.state[key] === undefined) throw this.noResponse();
    return compute();
  }

  async command(text) {
    try {
      await this.board.send(text);
    } catch (error) {
      this.log.warn(error.message);
      throw this.noResponse();
    }
  }

  noResponse() {
    return new this.hap.HapStatusError(this.hap.HAPStatus.SERVICE_COMMUNICATION_FAILURE);
  }

  boardChanged(key) {
    if (key === 'firmware') return this.setFirmware();
    for (const [kind, info] of Object.entries(KINDS)) {
      const stateKey = info.stateKey || kind;
      if (stateKey !== key) continue;
      const entry = this.kinds.get(kind) || this.ensure(kind);   // first report adds an extra
      entry.refresh();
    }
  }

  refreshAll() {
    for (const entry of this.kinds.values()) entry.refresh();
  }

  /** Shows every accessory as "No Response" until the board is back. */
  markAllOffline() {
    for (const { service } of this.kinds.values()) {
      for (const characteristic of service.characteristics) {
        if (characteristic.UUID === this.hap.Characteristic.Name.UUID) continue;
        characteristic.updateValue(this.noResponse());
      }
    }
  }

  setFirmware() {
    // HomeKit wants x.y.z; "1.1.0" passes, "1.1.0-sim" becomes "1.1.0".
    const match = String(this.board.state.firmware).match(/^\d+(\.\d+){0,2}/);
    if (!match) return;
    const { Service, Characteristic } = this.hap;
    for (const { accessory } of this.kinds.values()) {
      accessory.getService(Service.AccessoryInformation)
        .setCharacteristic(Characteristic.FirmwareRevision, match[0]);
    }
  }
}

module.exports = { HearthPlatform, PLATFORM_NAME, PLUGIN_NAME, KINDS };
