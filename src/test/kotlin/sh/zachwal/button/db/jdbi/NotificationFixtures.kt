package sh.zachwal.button.db.jdbi

import java.time.Instant

fun notification(
    id: Int = 1,
    sentDate: Instant = Instant.EPOCH,
    triggeredByContactId: Int? = null,
    eligibleCount: Int? = null,
    quietHoursCount: Int? = null,
    snoozedCount: Int? = null,
    notificationsOffCount: Int? = null,
    inactiveCount: Int? = null,
) = Notification(
    id = id,
    sentDate = sentDate,
    triggeredByContactId = triggeredByContactId,
    eligibleCount = eligibleCount,
    quietHoursCount = quietHoursCount,
    snoozedCount = snoozedCount,
    notificationsOffCount = notificationsOffCount,
    inactiveCount = inactiveCount,
)
