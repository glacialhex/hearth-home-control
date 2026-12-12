'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const { parseLine, commandKey, commands } = require('../lib/protocol');

test('parses every board line the app understands', () => {
  const cases = [
    ['TEMP:24.5', { type: 'state', key: 'temperature', value: 24.5 }],
    ['TEMP:-3.2', { type: 'state', key: 'temperature', value: -3.2 }],
    ['DOOR:OPEN', { type: 'state', key: 'doorOpen', value: true }],
    ['DOOR:CLOSED', { type: 'state', key: 'doorOpen', value: false }],
    ['LAMP:1', { type: 'state', key: 'lamp', value: true }],
    ['PLUG:0', { type: 'state', key: 'plug', value: false }],
    ['ALARM:1', { type: 'state', key: 'alarm', value: true }],
    ['LIMIT:-12', { type: 'state', key: 'limit', value: -12 }],
    ['MOTION:1', { type: 'state', key: 'motion', value: true }],
    ['LIGHT:42', { type: 'state', key: 'light', value: 42 }],
    ['GAS:7', { type: 'state', key: 'gas', value: 7 }],
    ['GASALARM:0', { type: 'state', key: 'gasAlarm', value: false }],
    ['LOCK:1', { type: 'state', key: 'lock', value: true }],
    ['FW:1.1.0', { type: 'state', key: 'firmware', value: '1.1.0' }],
    ['ACK:LAMP:1', { type: 'ack', command: 'LAMP:1' }],
    ['ACK:STATUS?', { type: 'ack', command: 'STATUS?' }],
    ['ERR:LOCK:1', { type: 'err', command: 'LOCK:1' }],
    ['TEMP:24.5\r', { type: 'state', key: 'temperature', value: 24.5 }],
  ];
  for (const [line, expected] of cases) assert.deepEqual(parseLine(line), expected, line);
});

test('rejects malformed lines', () => {
  for (const line of ['', 'TEMP:', 'TEMP:hot', 'TEMP:24.55', 'DOOR:AJAR', 'LAMP:2', 'LIMIT:3.5', 'ACK:', 'HELLO', 'OK+CONN']) {
    assert.equal(parseLine(line), null, line);
  }
});

test('builds commands like the protocol', () => {
  assert.equal(commands.lamp(true), 'LAMP:1');
  assert.equal(commands.plug(false), 'PLUG:0');
  assert.equal(commands.lock(true), 'LOCK:1');
  assert.equal(commands.limit(29.6), 'LIMIT:30');
  assert.equal(commands.status(), 'STATUS?');
  assert.equal(commandKey('LAMP:1'), 'LAMP');
  assert.equal(commandKey('STATUS?'), 'STATUS');
});
