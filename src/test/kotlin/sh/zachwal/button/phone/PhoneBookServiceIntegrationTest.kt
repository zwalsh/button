package sh.zachwal.button.phone

import com.google.common.truth.Truth.assertThat
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.jdbi.v3.core.Jdbi
import org.jdbi.v3.core.statement.UnableToExecuteStatementException
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.extension.ExtendWith
import sh.zachwal.button.config.MessagingConfig
import sh.zachwal.button.db.dao.ContactDAO
import sh.zachwal.button.db.extension.DatabaseExtension
import sh.zachwal.button.sms.MessageQueued
import sh.zachwal.button.sms.MessagingService
import sh.zachwal.button.sms.ValidNumber
import java.time.Instant

/** Covers signups that depend on the contact table's real constraints. */
@ExtendWith(DatabaseExtension::class)
class PhoneBookServiceIntegrationTest(private val jdbi: Jdbi) {

    private val messagingService: MessagingService = mockk()
    private lateinit var dao: ContactDAO
    private lateinit var service: PhoneBookService

    @BeforeEach
    fun setUp() {
        dao = jdbi.onDemand(ContactDAO::class.java)
        coEvery { messagingService.validateNumber(any()) } answers { ValidNumber(firstArg()) }
        coEvery { messagingService.sendMessage(any(), any()) } returns MessageQueued("", Instant.now())
        service = PhoneBookService(
            messagingService, dao, MessagingConfig(monthlyLimit = 600, adminPhone = "+18001234567")
        )
    }

    @Test
    fun `registering an existing number returns the existing contact unchanged`() {
        val original = dao.createContact("Alice", "+15550001")
        val inactive = dao.updateContactStatus(original.id, false)

        val result = runBlocking { service.register("Mallory", "+15550001") }

        assertThat(result).isEqualTo(inactive)
        assertThat(dao.selectContacts()).containsExactly(inactive)
        coVerify(exactly = 0) { messagingService.sendMessage(any(), any()) }
    }

    @Test
    fun `other database errors are still thrown`() {
        assertThrows<UnableToExecuteStatementException> {
            runBlocking { service.register("Alice", "not-e164") }
        }
    }
}
