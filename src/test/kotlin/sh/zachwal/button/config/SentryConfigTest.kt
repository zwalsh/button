package sh.zachwal.button.config

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import java.io.IOException

class SentryConfigTest {

    @Test
    fun `recognizes ktor ping timeouts`() {
        assertThat(isPingTimeout(IOException("Ping timeout"))).isTrue()
    }

    @Test
    fun `does not match other errors`() {
        assertThat(isPingTimeout(IOException("Connection reset"))).isFalse()
        assertThat(isPingTimeout(RuntimeException("Ping timeout"))).isFalse()
        assertThat(isPingTimeout(null)).isFalse()
    }
}
