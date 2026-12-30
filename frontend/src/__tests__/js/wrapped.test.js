import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import '../../main/js/wrapped.js';

const click = selector => document.querySelector(selector).click();

describe('wrapped', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['requestAnimationFrame', 'performance'] });
    document.body.innerHTML = `
      <section>
        <div class="question"><button class="press">Press</button></div>
        <div class="answer" hidden tabindex="-1"><p class="count-up">3,131</p><p class="count-up">7</p></div>
      </section>
      <a class="press" href="#">Press</a>
      <button class="share">Share</button>`;
  });

  afterEach(() => {
    vi.useRealTimers();
    window.location.hash = '';
    delete navigator.share;
    delete navigator.clipboard;
  });

  it('reveals and focuses the answer on a click', () => {
    click('.question .press');

    const answer = document.querySelector('.answer');
    expect(answer.hidden).toBe(false);
    expect(document.activeElement).toBe(answer);
    expect(document.querySelector('.question').inert).toBe(true);
  });

  it("doesn't reveal on touchend, which also ends a swipe", () => {
    document.querySelector('.question .press').dispatchEvent(new Event('touchend', { bubbles: true }));

    expect(document.querySelector('.answer').hidden).toBe(true);
  });

  it('counts up to the exact number, but not for small ones', () => {
    click('.question .press');
    const [big, small] = document.querySelectorAll('.count-up');
    expect(big.textContent).toBe('0');
    expect(small.textContent).toBe('7');

    vi.advanceTimersByTime(500);
    expect(big.textContent).not.toBe('3,131');

    vi.advanceTimersByTime(2000);
    expect(big.textContent).toBe('3,131');
  });

  it('leaves the last PRESS as a plain link', () => {
    expect(() => click('a.press')).not.toThrow();
  });

  it('opens the share sheet, and ignores it being closed', async () => {
    navigator.share = vi.fn().mockRejectedValue(new Error('closed'));
    click('.share');
    await Promise.resolve();

    expect(navigator.share).toHaveBeenCalledWith({ title: document.title, url: window.location.href });
    expect(document.querySelector('.share').textContent).toBe('Share');
  });

  it("copies the link when there's no share sheet", async () => {
    const writeText = vi.fn().mockResolvedValue();
    Object.defineProperty(navigator, 'clipboard', { value: { writeText }, configurable: true });
    click('.share');

    await vi.waitFor(() => expect(document.querySelector('.share').textContent).toBe('Link copied'));
    expect(writeText).toHaveBeenCalledWith(window.location.href);
  });
});
