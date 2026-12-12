'use strict';

// Drives HearthBoard against tools/board_sim.py, the stand-in for the real board.

const test = require('node:test');
const assert = require('node:assert/strict');
const path = require('node:path');
const { spawn } = require('node:child_process');
const { once } = require('node:events');
const { HearthBoard } = require('../lib/board');

const SIM = path.join(__dirname, '..', '..', 'tools', 'board_sim.py');
const quiet = { info() {}, warn() {}, debug() {}, error() {} };

async function startSim(...args) {
  const sim = spawn('python3', [SIM, '--quiet', ...args], { stdio: ['pipe', 'pipe', 'inherit'] });
  const [first] = await once(sim.stdout, 'data');
  return { sim, port: first.toString().trim() };
}

function waitFor(predicate, timeoutMs = 4000) {
  return new Promise((resolve, reject) => {
    const started = Date.now();
    const tick = () => {
      if (predicate()) return resolve();
      if (Date.now() - started > timeoutMs) return reject(new Error('timed out waiting'));
      setTimeout(tick, 20);
    };
    tick();
  });
}

test('board over the simulated serial port', async (t) => {
  const { sim, port } = await startSim('--light', '--gas');
  const board = new HearthBoard({ path: port, log: quiet, ackTimeoutMs: 1500, silenceMs: 2500 });
  t.after(async () => { await board.stop(); sim.kill(); });
  const room = (line) => sim.stdin.write(`${line}\n`);

  board.start();
  await waitFor(() => board.online && board.state.lock !== undefined);

  await t.test('reads the full status, extras included', () => {
    assert.equal(board.state.lamp, false);
    assert.equal(board.state.doorOpen, false);
    assert.equal(typeof board.state.temperature, 'number');
    assert.equal(board.state.limit, 30);
    assert.equal(board.state.light, 55);
    assert.equal(board.state.firmware, '1.1.0-sim');
  });

  await t.test('commands resolve on their ACK and update state', async () => {
    await board.send('LAMP:1');
    assert.equal(board.state.lamp, true);
    await board.send('PLUG:1');
    await board.send('LAMP:0');
    assert.equal(board.state.lamp, false);
    assert.equal(board.state.plug, true);
  });

  await t.test('the latch refuses while the door is open', async () => {
    room('door open');
    await waitFor(() => board.state.doorOpen === true);
    await assert.rejects(board.send('LOCK:1'), { code: 'refused' });
    room('door closed');
    await waitFor(() => board.state.doorOpen === false);
    await board.send('LOCK:1');
    assert.equal(board.state.lock, true);
    await board.send('LOCK:0');
  });

  await t.test('room changes arrive as events', async () => {
    const seen = [];
    board.on('change', (key, value) => seen.push([key, value]));
    room('motion 1');
    room('temp 33.0');
    await waitFor(() => board.state.motion === true && board.state.alarm === true);
    assert.ok(seen.some(([k, v]) => k === 'motion' && v === true));
    room('gas 60');
    await waitFor(() => board.state.gasAlarm === true);
  });

  await t.test('a refused command is not mistaken for a timeout', async () => {
    await assert.rejects(board.send('LIMIT:5000'), { code: 'refused' });
  });

  await t.test('a frozen board goes offline and pending commands fail', async () => {
    sim.kill('SIGSTOP');
    await assert.rejects(board.send('LAMP:1'), { code: /timeout|offline/ });
    await waitFor(() => !board.online, 4000);
    await assert.rejects(board.send('LAMP:1'), { code: 'offline' });
    sim.kill('SIGCONT');
    await waitFor(() => board.online, 4000);
    await board.send('LAMP:1');
  });
});
