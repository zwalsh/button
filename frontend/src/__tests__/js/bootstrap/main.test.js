import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import { firePointer } from '../testUtils.js';

const socketInstances = [];

vi.mock('../../../main/js/net/socket.js', () => {
  return {
    default: class SocketMock {
      constructor({ url, handlers } = {}) {
        this.url = url;
        this.handlers = handlers;
        this.sendPressing = vi.fn();
        this.sendReleased = vi.fn();
        socketInstances.push(this);
      }
    },
  };
});

const renderFloatingPressers = vi.fn();
vi.mock('../../../main/js/floatingPresserPositions.js', () => {
  return { renderFloatingPressers };
});

describe('bootstrap/main', () => {
  beforeEach(() => {
    vi.useFakeTimers();
    vi.resetModules();

    socketInstances.length = 0;
    renderFloatingPressers.mockClear();

    document.body.innerHTML = '';
    Object.defineProperty(globalThis, 'wsUrl', {
      value: 'ws://example',
      configurable: true,
      writable: true,
    });
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.restoreAllMocks();
  });

  async function loadModule() {
    await import('../../../main/js/bootstrap/main.js');
    expect(socketInstances.length).toBe(1);
    return socketInstances[0];
  }

  it('prevents default on contextmenu', async () => {
    await loadModule();

    const ev = new Event('contextmenu', { cancelable: true });
    document.dispatchEvent(ev);
    expect(ev.defaultPrevented).toBe(true);
  });

  it('updates press count DOM on CurrentCount messages', async () => {
    document.body.innerHTML = `
      <div id="buttonPressCount"></div>
      <div id="buttonPressCountWhite"></div>
    `;

    const socket = await loadModule();

    socket.handlers.onCurrentCount({ type: 'CurrentCount', count: 7 });

    expect(document.getElementById('buttonPressCount').innerText).toBe('BUTTON PRESSERS: 7');
    expect(document.getElementById('buttonPressCountWhite').innerText).toBe('BUTTON PRESSERS: 7');
  });

  it('does not throw if press count DOM nodes are missing', async () => {
    const socket = await loadModule();
    expect(() => socket.handlers.onCurrentCount({ type: 'CurrentCount', count: 1 })).not.toThrow();
  });

  it('tracks current pressers and renders on PersonPressing/PersonReleased', async () => {
    const socket = await loadModule();

    socket.handlers.onPersonPressing({ type: 'PersonPressing', displayName: 'alice' });
    socket.handlers.onPersonPressing({ type: 'PersonPressing', displayName: 'bob' });

    expect(renderFloatingPressers).toHaveBeenLastCalledWith(['alice', 'bob']);

    renderFloatingPressers.mockClear();

    socket.handlers.onPersonReleased({ type: 'PersonReleased', displayName: 'alice' });
    expect(renderFloatingPressers).not.toHaveBeenCalled();

    vi.advanceTimersByTime(100);
    expect(renderFloatingPressers).toHaveBeenCalledWith(['bob']);
  });

  it('Snapshot overwrites currentPressers and re-renders', async () => {
    const socket = await loadModule();

    socket.handlers.onPersonPressing({ type: 'PersonPressing', displayName: 'Alice' });
    renderFloatingPressers.mockClear();

    socket.handlers.onSnapshot({ type: 'Snapshot', count: 2, names: ['Bob', 'Carol'] });

    expect(renderFloatingPressers).toHaveBeenCalledWith(['Bob', 'Carol']);
  });

  it('Snapshot updates count DOM elements', async () => {
    document.body.innerHTML = `
      <div id="buttonPressCount"></div>
      <div id="buttonPressCountWhite"></div>
    `;

    const socket = await loadModule();

    socket.handlers.onSnapshot({ type: 'Snapshot', count: 5, names: [] });

    expect(document.getElementById('buttonPressCount').innerText).toBe('BUTTON PRESSERS: 5');
    expect(document.getElementById('buttonPressCountWhite').innerText).toBe('BUTTON PRESSERS: 5');
  });

  it('Snapshot updates daily stats DOM elements', async () => {
    document.body.innerHTML = `
      <div id="dailyStats"></div>
      <div id="dailyStatsWhite"></div>
    `;

    const socket = await loadModule();

    socket.handlers.onSnapshot({
      type: 'Snapshot', count: 0, names: [],
      dailyStats: { uniquePressers: 4, peakConcurrent: 2, totalPresses: 17 }
    });

    expect(document.getElementById('dailyStats').innerText).toBe('4 pressers today · 2 max at once · 17 presses');
    expect(document.getElementById('dailyStatsWhite').innerText).toBe('4 pressers today · 2 max at once · 17 presses');
  });

  it('DailyStats message updates daily stats DOM elements', async () => {
    document.body.innerHTML = `
      <div id="dailyStats"></div>
      <div id="dailyStatsWhite"></div>
    `;

    const socket = await loadModule();

    socket.handlers.onDailyStats({ type: 'DailyStats', uniquePressers: 4, peakConcurrent: 2, totalPresses: 17 });

    expect(document.getElementById('dailyStats').innerText).toBe('4 pressers today · 2 max at once · 17 presses');
    expect(document.getElementById('dailyStatsWhite').innerText).toBe('4 pressers today · 2 max at once · 17 presses');
  });

  it('setDailyStats uses singular presser and press for counts of 1', async () => {
    document.body.innerHTML = `<div id="dailyStats"></div>`;

    const socket = await loadModule();

    socket.handlers.onDailyStats({ type: 'DailyStats', uniquePressers: 1, peakConcurrent: 1, totalPresses: 1 });

    expect(document.getElementById('dailyStats').innerText).toBe('1 presser today · 1 press');
  });

  it('setDailyStats handles zeroes across the board (initial page load)', async () => {
    document.body.innerHTML = `<div id="dailyStats"></div>`;

    const socket = await loadModule();

    socket.handlers.onDailyStats({ type: 'DailyStats', uniquePressers: 0, peakConcurrent: 0, totalPresses: 0 });

    expect(document.getElementById('dailyStats').innerText).toBe('0 pressers today · 0 presses');
  });

  it('setDailyStats does not throw if DOM nodes are missing', async () => {
    const socket = await loadModule();
    expect(() => socket.handlers.onDailyStats({ type: 'DailyStats', uniquePressers: 1, peakConcurrent: 1, totalPresses: 1 })).not.toThrow();
  });

  it('Snapshot with empty names clears all pressers', async () => {
    const socket = await loadModule();

    socket.handlers.onPersonPressing({ type: 'PersonPressing', displayName: 'Alice' });
    renderFloatingPressers.mockClear();

    socket.handlers.onSnapshot({ type: 'Snapshot', count: 0, names: [] });

    expect(renderFloatingPressers).toHaveBeenCalledWith([]);
  });

  it('wires pointer events to sendPressing/sendReleased and shows signup after 16 presses', async () => {
    document.body.innerHTML = `
      <button id="pressMePls"></button>
      <div id="signup" style="display:none"></div>
    `;

    const socket = await loadModule();

    // Install pointer handlers
    window.dispatchEvent(new Event('load'));

    const button = document.getElementById('pressMePls');
    button.setPointerCapture = vi.fn();
    const signup = document.getElementById('signup');

    for (let i = 0; i < 16; i++) {
      firePointer(button, 'pointerdown', 1);
      firePointer(button, 'pointerup', 1);
    }

    expect(socket.sendPressing).toHaveBeenCalledTimes(16);
    expect(socket.sendReleased).toHaveBeenCalledTimes(16);
    expect(signup.style.display).toBe('block');
  });

  it('sends each press and release with its pointerId', async () => {
    document.body.innerHTML = `<button id="pressMePls"></button>`;
    const socket = await loadModule();
    window.dispatchEvent(new Event('load'));
    const button = document.getElementById('pressMePls');
    button.setPointerCapture = vi.fn();

    firePointer(button, 'pointerdown', 1);
    firePointer(button, 'pointerdown', 2);
    expect(socket.sendPressing.mock.calls).toEqual([[1], [2]]);

    firePointer(button, 'pointerup', 1);
    expect(socket.sendReleased.mock.calls).toEqual([[1]]);

    firePointer(button, 'pointercancel', 2);
    expect(socket.sendReleased.mock.calls).toEqual([[1], [2]]);
  });
});
