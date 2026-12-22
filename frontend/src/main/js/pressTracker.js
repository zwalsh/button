// Tracks each finger (or mouse) pressing an element, by pointerId, and ends each press exactly once.
//
// A press ends when the pointer lifts, the system takes it over (pointercancel), its capture is lost, or the page is
// hidden. Browsers often send several of these for one press; only the first counts.
//
// onPress and onRelease receive the pointerId and the number of pointers now down.
function trackPresses(element, { onPress, onRelease }) {
    const down = new Set();

    function end(pointerId) {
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

    document.addEventListener("visibilitychange", () => {
        if (document.visibilityState === "hidden") endAll();
    });
    // Some browsers leave a page without firing visibilitychange
    window.addEventListener("pagehide", endAll);
}

export { trackPresses };
