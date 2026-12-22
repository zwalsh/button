import { describe, it, expect, vi, afterEach } from 'vitest';
import '../../main/js/fireworks.js';
import { firePointer } from './testUtils.js';

describe('fireworks', () => {
  afterEach(() => vi.restoreAllMocks());

  it('stops only when the last finger lifts', () => {
    vi.spyOn(console, 'log').mockImplementation(() => {});
    document.body.innerHTML = '<div class="fw"></div><button id="pressMePls"></button>';
    const button = document.getElementById('pressMePls');
    button.setPointerCapture = vi.fn();
    const isOn = () => document.querySelector('.fw').classList.contains('firework');
    window.dispatchEvent(new Event('load'));

    firePointer(button, 'pointerdown', 1);
    firePointer(button, 'pointerdown', 2);
    expect(isOn()).toBe(true);

    firePointer(button, 'pointerup', 1);
    expect(isOn()).toBe(true);

    firePointer(button, 'pointerup', 2);
    expect(isOn()).toBe(false);
  });
});
