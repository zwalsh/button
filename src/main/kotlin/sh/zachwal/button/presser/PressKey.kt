package sh.zachwal.button.presser

/**
 * Identifies one press: one finger or mouse, from down to up. A person pressing with two fingers has two at once.
 *
 * Deliberately not a data class. Browsers can reuse a [pointerId], and old pages don't send one, so only the instance
 * itself identifies the press.
 */
class PressKey(val pointerId: Long? = null)
