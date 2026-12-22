import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import { trackPresses } from '../../main/js/pressTracker.js';
import { firePointer } from './testUtils.js';

describe('trackPresses', () => {
  let button, label, onPress, onRelease;

  beforeEach(() => {
    document.body.innerHTML = '<button><span>PRESS</span></button>';
    button = document.querySelector('button');
    label = document.querySelector('span');
    button.setPointerCapture = vi.fn();
    onPress = vi.fn();
    onRelease = vi.fn();
    trackPresses(button, { onPress, onRelease });
  });

  afterEach(() => vi.restoreAllMocks());

  function hidePage() {
    vi.spyOn(document, 'visibilityState', 'get').mockReturnValue('hidden');
    document.dispatchEvent(new Event('visibilitychange'));
  }

  it('captures the pointer on press', () => {
    firePointer(label, 'pointerdown', 7);
    expect(button.setPointerCapture).toHaveBeenCalledWith(7);
    expect(onPress).toHaveBeenCalledWith(7, 1);
  });

  it('still counts the press if the capture fails', () => {
    vi.spyOn(console, 'warn').mockImplementation(() => {});
    button.setPointerCapture.mockImplementation(() => { throw new Error('NotFoundError'); });

    firePointer(button, 'pointerdown', 1);
    firePointer(button, 'pointerup', 1);

    expect(onPress).toHaveBeenCalledTimes(1);
    expect(onRelease).toHaveBeenCalledTimes(1);
  });

  it.each(['pointerup', 'pointercancel', 'lostpointercapture'])('ends a press on %s', (type) => {
    firePointer(button, 'pointerdown', 1);
    firePointer(button, type, 1);
    expect(onRelease).toHaveBeenCalledWith(1, 0);
  });

  it('ends a press once when several end events arrive', () => {
    firePointer(button, 'pointerdown', 1);
    firePointer(button, 'pointerup', 1);
    firePointer(button, 'lostpointercapture', 1);
    hidePage();
    window.dispatchEvent(new Event('pagehide'));
    expect(onRelease).toHaveBeenCalledTimes(1);
  });

  it('keeps the press when the capture moves from the label to the button', () => {
    firePointer(label, 'pointerdown', 1);
    firePointer(label, 'lostpointercapture', 1);
    expect(onRelease).not.toHaveBeenCalled();
  });

  it('tracks fingers separately and reports how many are down', () => {
    firePointer(button, 'pointerdown', 1);
    firePointer(button, 'pointerdown', 2);
    firePointer(button, 'pointerup', 1);
    firePointer(button, 'pointerup', 2);
    expect(onPress.mock.calls).toEqual([[1, 1], [2, 2]]);
    expect(onRelease.mock.calls).toEqual([[1, 1], [2, 0]]);
  });

  it('ignores the end of a pointer that was not pressing', () => {
    firePointer(button, 'pointerup', 1);
    expect(onRelease).not.toHaveBeenCalled();
  });

  it('ends the old press first when the same pointer presses twice', () => {
    firePointer(button, 'pointerdown', 1);
    firePointer(button, 'pointerdown', 1);
    expect(onPress).toHaveBeenCalledTimes(2);
    expect(onRelease).toHaveBeenCalledTimes(1);
    expect(onRelease.mock.invocationCallOrder[0]).toBeLessThan(onPress.mock.invocationCallOrder[1]);
  });

  it('ends every press when the page is hidden, and ignores the later pointerup', () => {
    firePointer(button, 'pointerdown', 1);
    firePointer(button, 'pointerdown', 2);
    hidePage();
    firePointer(button, 'pointerup', 1);
    expect(onRelease.mock.calls).toEqual([[1, 1], [2, 0]]);
  });

  it('keeps presses when the page becomes visible', () => {
    firePointer(button, 'pointerdown', 1);
    document.dispatchEvent(new Event('visibilitychange'));
    expect(onRelease).not.toHaveBeenCalled();
  });

  it('ends every press on pagehide', () => {
    firePointer(button, 'pointerdown', 1);
    window.dispatchEvent(new Event('pagehide'));
    expect(onRelease).toHaveBeenCalledWith(1, 0);
  });
});
