package sh.zachwal.button.db.jdbi

import java.time.LocalDate

data class HourlyPresses(val contactId: Int, val date: LocalDate, val hour: Int, val presses: Int)
