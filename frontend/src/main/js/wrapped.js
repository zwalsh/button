const COUNT_UP_MS = 1500;

function reveal(button) {
    const question = button.closest('.question');
    const answer = question.nextElementSibling;

    answer.hidden = false;
    // Out of reach of the keyboard and screen readers, but still visible while the answer spreads over it
    question.inert = true;
    answer.focus({ preventScroll: true });

    answer.querySelectorAll('.count-up').forEach(countUp);
}

function countUp(element) {
    const finalText = element.textContent;
    const target = parseInt(finalText.replaceAll(',', ''), 10);
    const reducedMotion = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches;

    // No point in animating if it won't tick up every frame
    if (target < 10 || reducedMotion) {
        return;
    }

    let start;
    function update(now) {
        start ??= now;
        const progress = Math.min((now - start) / COUNT_UP_MS, 1);
        if (progress === 1) {
            element.textContent = finalText;
            return;
        }
        element.textContent = Math.round(target * (1 - (1 - progress) ** 3)).toLocaleString('en-US');
        requestAnimationFrame(update);
    }
    element.textContent = '0';
    requestAnimationFrame(update);
}

async function share(button) {
    const url = window.location.href;
    if (navigator.share) {
        // Rejects when the person closes the share sheet
        await navigator.share({ title: document.title, url }).catch(() => {});
        return;
    }
    try {
        await navigator.clipboard.writeText(url);
        button.textContent = 'Link copied';
    } catch {
        button.textContent = "Couldn't copy";
    }
}

// prevent right-click weirdness on mobile when holding the button
document.addEventListener('contextmenu', event => event.preventDefault());

// Not touchend or mouseup: a click isn't sent when a touch turns into a swipe, and Enter sends one too
document.addEventListener('click', event => {
    const press = event.target.closest('.question .press');
    if (press) {
        reveal(press);
    }
    const shareButton = event.target.closest('.share');
    if (shareButton) {
        share(shareButton);
    }
});

export { reveal, countUp, share };
