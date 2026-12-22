package sh.zachwal.button.presser

/**
 * Observer interface for reacting to Presser state changes (pressed, released, disconnected).
 *
 * A person can hold several presses at once, one per finger, so [pressed] and [released] say which press they are about.
 * [released] doesn't mean the person stopped pressing: check [Presser.isPressing]. [disconnected] ends every press.
 *
 * Implementations (like PresserManager, MultiPresserObserver) coordinate global state and broadcast updates.
 */
interface PresserObserver {

    suspend fun pressed(presser: Presser, press: PressKey)

    suspend fun released(presser: Presser, press: PressKey)

    suspend fun disconnected(presser: Presser)
}
