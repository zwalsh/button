package sh.zachwal.button.phone

import com.google.common.util.concurrent.ThreadFactoryBuilder
import com.google.inject.Inject
import com.google.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import org.jdbi.v3.core.statement.UnableToExecuteStatementException
import org.slf4j.LoggerFactory
import sh.zachwal.button.config.MessagingConfig
import sh.zachwal.button.db.dao.ContactDAO
import sh.zachwal.button.db.jdbi.Contact
import sh.zachwal.button.sms.InvalidNumber
import sh.zachwal.button.sms.MessagingService
import sh.zachwal.button.sms.ValidNumber
import java.sql.SQLException
import java.util.concurrent.Executors
import kotlin.concurrent.thread

class InvalidNumberException(val invalidNumber: InvalidNumber) : Exception(invalidNumber.reason)

// Signups using this name are being used to probe/validate phone numbers via the public
// signup form (no messages have gone out, no other signal to key off yet). Shadowban them by
// deactivating on creation rather than rejecting outright, so the bot sees the same success
// response and keeps using this form as its number-validity oracle instead of adapting.
private val SHADOWBANNED_NAMES = setOf("test")

private const val UNIQUE_VIOLATION = "23505"

@Singleton
class PhoneBookService @Inject constructor(
    private val messagingService: MessagingService,
    private val contactDAO: ContactDAO,
    private val messagingConfig: MessagingConfig,
) {

    private val logger = LoggerFactory.getLogger(PhoneBookService::class.java)

    private val threadPool = Executors.newFixedThreadPool(
        1,
        ThreadFactoryBuilder()
            .setNameFormat("phone-book-service-thread-%d")
            .build()
    )

    // Use supervisor so individual coroutines can fail independently
    private val scope = CoroutineScope(threadPool.asCoroutineDispatcher() + SupervisorJob())

    init {
        Runtime.getRuntime().addShutdownHook(
            thread(start = false) {
                threadPool.shutdownNow()
            }
        )
    }

    /**
     * Creates a contact for [number]. If the number is already registered, returns the existing contact
     * unchanged: anyone can submit the form, so a repeat signup must not rename or reactivate a contact.
     */
    suspend fun register(name: String, number: String): Contact {
        val validNumber = when (val validated = messagingService.validateNumber(number)) {
            is InvalidNumber -> throw InvalidNumberException(validated)
            is ValidNumber -> validated.validNumber
        }

        // Rely on the unique index rather than checking first, so a double-submitted form is handled too
        val contact = try {
            contactDAO.createContact(name, validNumber)
        } catch (e: UnableToExecuteStatementException) {
            if ((e.cause as? SQLException)?.sqlState != UNIQUE_VIOLATION) throw e
            val existing = contactDAO.findContactByPhoneNumber(validNumber) ?: throw e
            logger.info("Signup for a number that is already registered, contact id={}", existing.id)
            return existing
        }

        val finalContact = if (name.trim().lowercase() in SHADOWBANNED_NAMES) {
            contactDAO.updateContactStatus(contact.id, false) ?: contact
        } else {
            contact
        }

        // TODO: Once the opt-in flow is built, notifications_enabled should default to false here.
        // The contact proves phone ownership by clicking the SMS link, landing on /contact, and toggling on.

        scope.launch {
            messagingService.sendMessage(
                messagingConfig.adminPhone,
                "New contact just signed up: ${contact.name} at ${contact.phoneNumber}."
            )
        }

        return finalContact
    }

    fun contacts(): List<Contact> {
        return contactDAO.selectContacts()
    }

    fun updateContactStatus(contactId: Int, active: Boolean): UpdateContactResult {
        return contactDAO.updateContactStatus(contactId, active)?.let {
            UpdatedContact(it)
        } ?: ContactNotFound
    }
}
