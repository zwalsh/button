// Tracks each finger (or mouse) pressing an element, by pointerId, and ends each press exactly once.
//
// A press ends when the pointer lifts, the system takes it over (pointercancel), its capture is lost, or the page is
// hidden. Browsers often send several of these for one press; only the first counts. In case a browser sends none of them,
// we also end every touch press once no fingers are left on the screen.
//
// onPress and onRelease receive the pointerId and the number of pointers now down.
function trackPresses(element, { onPress, onRelease }) {
    const down = new Set();
    const touchStarts = new Map(); // when each finger in down landed, by pointerId

    function end(pointerId) {
        touchStarts.delete(pointerId);
        if (down.delete(pointerId)) onRelease(pointerId, down.size);
    }

    function endAll() {
        Array.from(down).forEach(end);
    }

    element.addEventListener("pointerdown", (event) => {
        const { pointerId } = event;
        // Still down from before means its end was never reported
        end(pointerId);
        down.add(pointerId);
        if (event.pointerType === "touch") touchStarts.set(pointerId, performance.now());
        try {
            // Without this, a mouse released outside the element never sends it a pointerup
            element.setPointerCapture(pointerId);
        } catch (e) {
            // The pointer is already gone. The press still counts.
            console.warn("Could not capture pointer", pointerId, e);
        }
        onPress(pointerId, down.size);
    });

    element.addEventListener("pointerup", (event) => end(event.pointerId));
    element.addEventListener("pointercancel", (event) => end(event.pointerId));
    element.addEventListener("lostpointercapture", (event) => {
        // A touch starts out captured by the child it landed on (such as the PRESS label). Moving the capture to
        // element can fire this event on the child, which bubbles up here but doesn't end the press.
        if (event.target === element) end(event.pointerId);
    });

    // One press stayed down until a reload, probably because the browser never reported its end. Touch events list the
    // fingers still on the screen. We only check for an empty list, because a touch's identifier isn't always its pointerId.
    // See docs/stuck-press-investigation.md
    function endMissedTouches(event) {
        if (event.touches.length > 0) return;
        Array.from(touchStarts).forEach(([pointerId, start]) => {
            end(pointerId);
            reportMissedRelease(event.type, Math.round(performance.now() - start));
        });
    }

    window.addEventListener("touchend", endMissedTouches);
    window.addEventListener("touchcancel", endMissedTouches);

    document.addEventListener("visibilitychange", () => {
        if (document.visibilityState === "hidden") endAll();
    });
    // Some browsers leave a page without firing visibilitychange
    window.addEventListener("pagehide", endAll);
}

function reportMissedRelease(endedBy, heldMs) {
    // The time is in the message because Sentry drops a repeat of the same message. The fingerprint groups them anyway.
    window.Sentry?.captureMessage?.(`Ended a touch press with no pointerup after ${heldMs}ms (${endedBy})`, {
        level: "warning",
        fingerprint: ["missed-touch-release"],
    });
}

export { trackPresses };
