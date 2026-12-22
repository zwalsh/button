import { trackPresses } from './pressTracker.js';

function fireworksPressing() {
    console.log("turn on fireworks");

    Array.from(document.getElementsByClassName("fw")).forEach((elt) => {
        elt.classList.add("firework");
    });
}

function fireworksReleasing() {
    console.log("turn off fireworks");

    Array.from(document.getElementsByClassName("fw")).forEach((elt) => {
        elt.classList.remove("firework");
    });
}

window.addEventListener("load", function () {
    let button = document.getElementById("pressMePls");
    console.log("setting up firework hooks");

    trackPresses(button, {
        onPress: () => fireworksPressing(),
        onRelease: (pointerId, stillDown) => {
            if (stillDown === 0) fireworksReleasing();
        },
    });
}, false);


export { fireworksPressing, fireworksReleasing };
