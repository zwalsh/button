package sh.zachwal.button.db.jdbi

/** How often a contact answered a text by pressing, and the quickest they ever did. */
data class TextsAnswered(val contactId: Int, val answered: Int, val fastestMillis: Long)
