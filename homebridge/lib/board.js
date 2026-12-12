'use strict';

const { EventEmitter } = require('node:events');
const { SerialPort, ReadlineParser } = require('serialport');
const { parseLine, commands } = require('./protocol');

// The LaunchPad's debug USB port (Stellaris In-Circuit Debug Interface).
const TI_ICDI = { vendorId: '1cbe', productId: '00fd' };

const ACK_TIMEOUT_MS = 3000;
const SILENCE_MS = 5000;          // the board sends TEMP every second
const RETRY_MIN_MS = 2000;
const RETRY_MAX_MS = 30000;

class BoardError extends Error {
  constructor(code, message) {
    super(message);
    this.code = code;             // 'refused' | 'timeout' | 'offline'
  }
}

/**
 * One board on a serial port. Keeps the port open (reopening it if it goes away),
 * tracks the state the board reports, and turns commands into promises that settle
 * on the board's ACK or ERR.
 *
 * Events: 'online', 'offline', 'change' (key, value, state), 'line' (text).
 */
class HearthBoard extends EventEmitter {
  constructor({ path, baudRate = 115200, log = console, ackTimeoutMs = ACK_TIMEOUT_MS, silenceMs = SILENCE_MS } = {}) {
    super();
    this.path = path || null;     // null: find the LaunchPad
    this.baudRate = baudRate;
    this.log = log;
    this.ackTimeoutMs = ackTimeoutMs;
    this.silenceMs = silenceMs;
    this.state = {};
    this.online = false;
    this.port = null;
    this.waiters = [];
    this.stopped = true;
    this.retryMs = RETRY_MIN_MS;
    this.retryTimer = null;
    this.silenceTimer = null;
    this.nudgeTimer = null;
    this.lastProblem = null;
  }

  start() {
    if (!this.stopped) return;
    this.stopped = false;
    this.open();
  }

  async stop() {
    this.stopped = true;
    clearTimeout(this.retryTimer);
    clearTimeout(this.silenceTimer);
    clearInterval(this.nudgeTimer);
    this.failAll(new BoardError('offline', 'stopped'));
    const port = this.port;
    this.port = null;
    if (port && port.isOpen) await new Promise((resolve) => port.close(() => resolve()));
    this.setOnline(false);
  }

  /** Sends a command and resolves once the board ACKs that exact command. */
  send(command) {
    if (!this.online || !this.port) {
      return Promise.reject(new BoardError('offline', 'The board is not connected.'));
    }
    return new Promise((resolve, reject) => {
      const waiter = { command, resolve, reject, timer: null };
      waiter.timer = setTimeout(() => {
        this.removeWaiter(waiter);
        reject(new BoardError('timeout', `The board did not answer ${command}.`));
      }, this.ackTimeoutMs);
      this.waiters.push(waiter);
      this.write(command);
    });
  }

  // --- port ---------------------------------------------------------------

  async open() {
    if (this.stopped) return;
    let path = this.path;
    try {
      if (!path) path = await findLaunchPad();
      if (!path) throw new Error('no LaunchPad found (USB vendor 1cbe, product 00fd)');
    } catch (error) {
      this.problem(`Waiting for the board: ${error.message}`);
      return this.retry();
    }

    const port = new SerialPort({ path, baudRate: this.baudRate, autoOpen: false });
    this.port = port;
    const parser = port.pipe(new ReadlineParser({ delimiter: '\n' }));
    parser.on('data', (text) => this.receive(text));
    port.on('close', () => this.lost(port, 'port closed'));
    port.on('error', (error) => this.lost(port, error.message));

    port.open((error) => {
      if (error) {
        this.port = null;
        this.problem(`Can't open ${path}: ${error.message}`);
        return this.retry();
      }
      this.log.info(`Opened ${path} at ${this.baudRate} baud`);
      clearInterval(this.nudgeTimer);
      this.nudgeTimer = nudgeOnReadable(port);
      this.lastProblem = null;
      this.retryMs = RETRY_MIN_MS;
      // A bare newline ends any half line in the board's buffer; EXT:1 turns on the
      // extra sensor lines; STATUS? fills in the rest. Online comes with the first answer.
      this.write('');
      this.write(commands.extended(true));
      this.write(commands.status());
      this.armSilence();
    });
  }

  lost(port, reason) {
    if (!port || port !== this.port) return;
    this.port = null;
    clearTimeout(this.silenceTimer);
    clearInterval(this.nudgeTimer);
    if (port.isOpen) port.close(() => {});
    this.problem(`Lost the board: ${reason}`);
    this.setOnline(false);
    this.failAll(new BoardError('offline', 'The board disconnected.'));
    this.retry();
  }

  retry() {
    if (this.stopped) return;
    clearTimeout(this.retryTimer);
    this.retryTimer = setTimeout(() => this.open(), this.retryMs);
    this.retryMs = Math.min(this.retryMs * 2, RETRY_MAX_MS);
  }

  write(line) {
    if (this.port && this.port.isOpen) this.port.write(`${line}\n`);
  }

  /** Logs a problem once, not on every retry. */
  problem(message) {
    if (message === this.lastProblem) return this.log.debug(message);
    this.lastProblem = message;
    this.log.warn(message);
  }

  // --- incoming -------------------------------------------------------------

  receive(text) {
    const line = String(text).replace(/\r/g, '').trim();
    if (!line) return;
    this.emit('line', line);
    this.armSilence();
    if (!this.online) {
      this.setOnline(true);
      // Reconnected after silence: ask again so nothing is stale.
      if (this.state.temperature !== undefined) {
        this.write(commands.extended(true));
        this.write(commands.status());
      }
    }

    const message = parseLine(line);
    if (!message) return;
    if (message.type === 'state') return this.update(message.key, message.value);

    const parsed = message.command.match(/^(LAMP|PLUG|LOCK):([01])$/);
    if (message.type === 'ack') {
      // ACKs go to every link, so one can also report a change made from the app.
      if (parsed) this.update(parsed[1].toLowerCase(), parsed[2] === '1');
      const limit = message.command.match(/^LIMIT:(-?\d+)$/);
      if (limit) this.update('limit', Number(limit[1]));
      this.settle(message.command, null);
    } else {
      this.settle(message.command, new BoardError('refused', `The board refused ${message.command}.`));
    }
  }

  update(key, value) {
    if (this.state[key] === value) return;
    this.state[key] = value;
    this.emit('change', key, value, this.state);
  }

  armSilence() {
    clearTimeout(this.silenceTimer);
    const port = this.port;
    this.silenceTimer = setTimeout(() => {
      // A board that stops talking may be frozen, reset, or behind a dead port. Closing
      // and reopening covers all three; if the board is fine, it just answers again.
      this.lost(port, 'no data for ' + Math.round(this.silenceMs / 1000) + ' s');
    }, this.silenceMs);
  }

  setOnline(online) {
    if (this.online === online) return;
    this.online = online;
    if (online) this.log.info('Board online');
    this.emit(online ? 'online' : 'offline');
  }

  // --- waiters --------------------------------------------------------------

  settle(command, error) {
    const done = this.waiters.filter((w) => w.command === command);
    for (const waiter of done) {
      this.removeWaiter(waiter);
      if (error) waiter.reject(error); else waiter.resolve();
    }
  }

  removeWaiter(waiter) {
    clearTimeout(waiter.timer);
    this.waiters = this.waiters.filter((w) => w !== waiter);
  }

  failAll(error) {
    const all = this.waiters;
    this.waiters = [];
    for (const waiter of all) {
      clearTimeout(waiter.timer);
      waiter.reject(error);
    }
  }
}

// serialport's native poller says "readable" from a native callback, and the read that
// was waiting on it is a promise continuation. On current Node nothing runs pending
// promise work after that callback, so a line can sit until an unrelated timer fires:
// ACKs then show up after the 3 s timeout. Queuing a macrotask on every "readable"
// makes Node run the read at once. If a future serialport hides the poller, fall back
// to a light heartbeat that has the same effect.
function nudgeOnReadable(port) {
  const poller = port.port && port.port.poller;
  if (poller && typeof poller.on === 'function') {
    poller.on('readable', () => setImmediate(() => {}));
    return null;
  }
  return setInterval(() => {}, 25);
}

async function findLaunchPad() {
  const ports = await SerialPort.list();
  const match = ports.find((p) =>
    (p.vendorId || '').toLowerCase() === TI_ICDI.vendorId &&
    (p.productId || '').toLowerCase() === TI_ICDI.productId);
  return match ? match.path : null;
}

module.exports = { HearthBoard, BoardError, findLaunchPad };
