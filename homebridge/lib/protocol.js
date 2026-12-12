'use strict';

// The board's text protocol, one line at a time. Mirrors the iPhone app's parser
// (app/Hearth/Protocol/BoardMessage.swift) so both read the board the same way.

const BOOLEAN_KEYS = {
  LAMP: 'lamp',
  PLUG: 'plug',
  ALARM: 'alarm',
  MOTION: 'motion',
  GASALARM: 'gasAlarm',
  LOCK: 'lock',
  OLED: 'display',
};

const INTEGER_KEYS = {
  LIMIT: 'limit',
  LIGHT: 'light',
  GAS: 'gas',
};

/**
 * Parses one line from the board.
 * @returns {{type: 'state', key: string, value: any} | {type: 'ack' | 'err', command: string} | null}
 */
function parseLine(raw) {
  const line = String(raw).replace(/\r/g, '').trim();
  const colon = line.indexOf(':');
  if (colon <= 0) return null;
  const key = line.slice(0, colon).toUpperCase();
  const value = line.slice(colon + 1).trim();

  if (key === 'ACK' || key === 'ERR') {
    return value ? { type: key === 'ACK' ? 'ack' : 'err', command: value.toUpperCase() } : null;
  }
  if (key === 'TEMP') {
    if (!/^-?\d+(\.\d)?$/.test(value)) return null;
    return { type: 'state', key: 'temperature', value: Number(value) };
  }
  if (key === 'DOOR') {
    if (value !== 'OPEN' && value !== 'CLOSED') return null;
    return { type: 'state', key: 'doorOpen', value: value === 'OPEN' };
  }
  if (key === 'FW') {
    return value ? { type: 'state', key: 'firmware', value } : null;
  }
  if (key in BOOLEAN_KEYS) {
    if (value !== '0' && value !== '1') return null;
    return { type: 'state', key: BOOLEAN_KEYS[key], value: value === '1' };
  }
  if (key in INTEGER_KEYS) {
    if (!/^-?\d+$/.test(value)) return null;
    return { type: 'state', key: INTEGER_KEYS[key], value: Number(value) };
  }
  return null;
}

/** Commands for the same setting share a key, so a newer one replaces an older one. */
function commandKey(command) {
  return command.split(/[:?]/)[0];
}

const commands = {
  lamp: (on) => `LAMP:${on ? 1 : 0}`,
  plug: (on) => `PLUG:${on ? 1 : 0}`,
  lock: (locked) => `LOCK:${locked ? 1 : 0}`,
  limit: (celsius) => `LIMIT:${Math.round(celsius)}`,
  status: () => 'STATUS?',
  extended: (on) => `EXT:${on ? 1 : 0}`,
};

module.exports = { parseLine, commandKey, commands };
