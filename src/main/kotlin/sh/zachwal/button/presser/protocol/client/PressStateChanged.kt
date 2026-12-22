package sh.zachwal.button.presser.protocol.client

/**
 * A press started or ended. [pointerId] is the browser's id for the finger or mouse, so each release can be matched to
 * its press. Pages loaded before the client started sending it (December 2026) leave it out.
 */
data class PressStateChanged(val state: PressState, val pointerId: Long? = null) : ClientMessage
