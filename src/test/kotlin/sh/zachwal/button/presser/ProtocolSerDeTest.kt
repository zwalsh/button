package sh.zachwal.button.presser

import com.fasterxml.jackson.databind.SerializationFeature
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import org.junit.jupiter.api.Test
import sh.zachwal.button.guice.JacksonModule
import sh.zachwal.button.presser.protocol.client.ClientMessage
import sh.zachwal.button.presser.protocol.client.PressState
import sh.zachwal.button.presser.protocol.client.PressStateChanged
import sh.zachwal.button.presser.protocol.server.CurrentCount
import sh.zachwal.button.presser.protocol.server.DailyStats
import sh.zachwal.button.presser.protocol.server.PersonPressing
import sh.zachwal.button.presser.protocol.server.PersonReleased
import sh.zachwal.button.presser.protocol.server.ServerMessage
import kotlin.test.assertEquals
import kotlin.test.assertTrue

internal class ProtocolSerDeTest {

    private val mapper = jacksonObjectMapper()
        .registerModule(JavaTimeModule())
        .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)

    @Test
    fun `client messages parse with and without a pointerId`() {
        val productionMapper = JacksonModule().objectMapper()
        val expected = mapOf(
            """{"type":"PressStateChanged","state":"PRESSING"}""" to PressStateChanged(PressState.PRESSING),
            """{"type":"PressStateChanged","state":"PRESSING","pointerId":0}""" to PressStateChanged(PressState.PRESSING, 0),
            """{"type":"PressStateChanged","state":"RELEASED","pointerId":-1}""" to PressStateChanged(PressState.RELEASED, -1),
            """{"type":"PressStateChanged","state":"RELEASED","pointerId":4294967296}""" to
                PressStateChanged(PressState.RELEASED, 4294967296),
        )

        expected.forEach { (json, message) -> assertEquals(message, productionMapper.readValue<ClientMessage>(json)) }
    }

    @Test
    fun `serialize and deserialize client PressStateChanged`() {
        val msg: ClientMessage = PressStateChanged(PressState.PRESSING)
        val json = mapper.writeValueAsString(msg)

        val parsed = mapper.readValue<ClientMessage>(json)
        assertTrue(parsed is PressStateChanged)
        assertEquals(PressState.PRESSING, parsed.state)
    }

    @Test
    fun `serialize and deserialize server CurrentCount`() {
        val msg: ServerMessage = CurrentCount(123)
        val json = mapper.writeValueAsString(msg)

        val parsed = mapper.readValue<ServerMessage>(json)
        assertTrue(parsed is CurrentCount)
        assertEquals(123, parsed.count)
    }

    @Test
    fun `serialize and deserialize server PersonPressing`() {
        val msg: ServerMessage = PersonPressing("Alice")
        val json = mapper.writeValueAsString(msg)

        val parsed = mapper.readValue<ServerMessage>(json)
        assertTrue(parsed is PersonPressing)
        assertEquals("Alice", parsed.displayName)
    }

    @Test
    fun `serialize and deserialize server PersonReleased`() {
        val msg: ServerMessage = PersonReleased("Alice")
        val json = mapper.writeValueAsString(msg)

        val parsed = mapper.readValue<ServerMessage>(json)
        assertTrue(parsed is PersonReleased)
        assertEquals("Alice", (parsed as PersonReleased).displayName)
    }

    @Test
    fun `wire format matches what the frontend expects`() {
        val productionMapper = JacksonModule().objectMapper()
        val stats = DailyStats(uniquePressers = 1, peakConcurrent = 2, totalPresses = 3)
        val expected = mapOf(
            CurrentCount(5) to """{"type":"CurrentCount","count":5}""",
            PersonPressing("Alice") to """{"type":"PersonPressing","displayName":"Alice"}""",
            PersonReleased("Alice") to """{"type":"PersonReleased","displayName":"Alice"}""",
            stats to """{"type":"DailyStats","uniquePressers":1,"peakConcurrent":2,"totalPresses":3}""",
        )

        expected.forEach { (message, json) ->
            assertEquals(productionMapper.readTree(json), productionMapper.valueToTree(message))
        }
    }
}
