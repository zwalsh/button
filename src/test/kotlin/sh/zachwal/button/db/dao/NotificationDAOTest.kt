package sh.zachwal.button.db.dao

import com.google.common.truth.Truth.assertThat
import org.jdbi.v3.core.Jdbi
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import sh.zachwal.button.db.extension.DatabaseExtension
import sh.zachwal.button.db.jdbi.Notification
import sh.zachwal.button.db.jdbi.SentMessage
import java.time.Duration
import java.time.temporal.ChronoUnit

@ExtendWith(DatabaseExtension::class)
class NotificationDAOTest(private val jdbi: Jdbi) {

    private lateinit var dao: NotificationDAO
    private lateinit var contactDAO: ContactDAO
    private lateinit var sentMessageDAO: SentMessageDAO

    @BeforeEach
    fun setUp() {
        dao = jdbi.onDemand(NotificationDAO::class.java)
        contactDAO = jdbi.onDemand(ContactDAO::class.java)
        sentMessageDAO = jdbi.onDemand(SentMessageDAO::class.java)
    }

    private fun create(contactId: Int? = null, daysAgo: Int = 0): Notification {
        val notification = dao.createNotification(
            triggeredByContactId = contactId,
            eligibleCount = 1,
            quietHoursCount = 2,
            snoozedCount = 3,
            notificationsOffCount = 4,
            inactiveCount = 5,
        )
        jdbi.useHandle<Exception> {
            it.execute(
                "update notification set sent_date = sent_date - ? * interval '1 day' where id = ?",
                daysAgo,
                notification.id
            )
        }
        return notification.copy(sentDate = notification.sentDate.minus(Duration.ofDays(daysAgo.toLong())))
    }

    @Test
    fun `recentNotifications has the trigger and the counts`() {
        val jenna = contactDAO.createContact("Jenna", "+15550001")
        create(jenna.id)

        val details = dao.recentNotifications(10).single()
        val notification = details.notification
        assertThat(notification).isEqualTo(dao.getLatestNotification())
        assertThat(notification.triggeredByContactId).isEqualTo(jenna.id)
        assertThat(details.triggeredByName).isEqualTo("Jenna")
        assertThat(details.sentCount).isEqualTo(0)
        assertThat(notification.eligibleCount).isEqualTo(1)
        assertThat(notification.quietHoursCount).isEqualTo(2)
        assertThat(notification.snoozedCount).isEqualTo(3)
        assertThat(notification.notificationsOffCount).isEqualTo(4)
        assertThat(notification.inactiveCount).isEqualTo(5)
    }

    @Test
    fun `recentNotifications reads rows from before the details were recorded`() {
        jdbi.useHandle<Exception> { it.execute("insert into notification default values") }

        val details = dao.recentNotifications(10).single()
        val notification = details.notification
        assertThat(details.triggeredByName).isNull()
        assertThat(notification.eligibleCount).isNull()
        assertThat(notification.quietHoursCount).isNull()
    }

    @Test
    fun `recentNotifications is newest first, up to the limit`() {
        val oldest = create(daysAgo = 4)
        val newest = create()
        val middle = create(daysAgo = 2)

        assertThat(dao.recentNotifications(2).map { it.notification.id }).containsExactly(newest.id, middle.id).inOrder()
        assertThat(dao.recentNotifications(3).last().notification.id).isEqualTo(oldest.id)
    }

    @Test
    fun `sentCount only includes texts sent for that notification`() {
        val contact = contactDAO.createContact("Jenna", "+15550001")
        val older = create(daysAgo = 2)
        val newer = create()
        listOf(
            // Twilio's dates are cut off to the second
            newer.sentDate.truncatedTo(ChronoUnit.SECONDS),
            newer.sentDate.plusSeconds(5),
            // Unrelated, such as a Wrapped text
            older.sentDate.plus(Duration.ofHours(3)),
            older.sentDate.plusSeconds(300),
        ).forEachIndexed { i, date -> sentMessageDAO.recordSentMessage(SentMessage("SM$i", date, contact.id)) }

        val counts = dao.recentNotifications(10).associate { it.notification.id to it.sentCount }
        assertThat(counts).containsExactly(newer.id, 2, older.id, 1)
    }

    @Test
    fun `countInactiveContacts leaves out active contacts`() {
        contactDAO.createContact("Active", "+15550001")
        val inactive = contactDAO.createContact("Inactive", "+15550002")
        contactDAO.updateContactStatus(inactive.id, false)

        assertThat(contactDAO.countInactiveContacts()).isEqualTo(1)
    }
}
