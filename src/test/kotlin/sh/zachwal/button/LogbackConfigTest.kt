package sh.zachwal.button

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.LoggerContext
import ch.qos.logback.classic.encoder.PatternLayoutEncoder
import ch.qos.logback.classic.joran.JoranConfigurator
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.classic.spi.LoggingEvent
import ch.qos.logback.core.ConsoleAppender
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import java.time.ZoneId

class LogbackConfigTest {

    @Test
    fun `log timestamps use the calendar year in the last week of December`() {
        val context = LoggerContext()
        JoranConfigurator().apply { setContext(context) }.doConfigure(javaClass.getResource("/logback.xml"))
        val root = context.getLogger(Logger.ROOT_LOGGER_NAME)
        val encoder = (root.getAppender("STDOUT") as ConsoleAppender<ILoggingEvent>).encoder as PatternLayoutEncoder
        val event = LoggingEvent("", root, Level.INFO, "hello", null, null).apply {
            timeStamp = LocalDateTime.of(2026, 12, 28, 12, 0)
                .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }

        assertThat(encoder.layout.doLayout(event)).startsWith("2026-12-28 12:00:00.000 ")
    }
}
