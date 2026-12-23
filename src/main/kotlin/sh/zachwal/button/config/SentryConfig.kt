package sh.zachwal.button.config

import io.sentry.Sentry
import java.io.IOException

data class SentryConfig constructor(
    val kotlinDsn: String,
    val jsDsn: String,
)

lateinit var jsDsn: String
lateinit var jsEnv: String

/**
 * Ktor throws this, uncaught, when a WebSocket client stops answering pings, e.g. because a phone went to
 * sleep. It's routine, so it isn't worth reporting.
 */
internal fun isPingTimeout(throwable: Throwable?): Boolean =
    throwable is IOException && throwable.message == "Ping timeout"

fun initSentry(sentryConfig: SentryConfig, environment: String) {
    jsDsn = sentryConfig.jsDsn
    jsEnv = environment
    Sentry.init { options ->
        options.dsn = sentryConfig.kotlinDsn
        options.environment = environment
        options.setBeforeSend { event, _ -> event.takeUnless { isPingTimeout(it.throwable) } }
    }
}
