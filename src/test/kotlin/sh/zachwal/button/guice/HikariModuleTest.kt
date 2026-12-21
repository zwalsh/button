package sh.zachwal.button.guice

import com.google.common.truth.Truth.assertThat
import com.zaxxer.hikari.HikariDataSource
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.extension.ExtendWith
import org.postgresql.ds.PGSimpleDataSource
import sh.zachwal.button.config.AppConfig
import sh.zachwal.button.db.extension.ButtonPostgresContainer
import sh.zachwal.button.db.extension.DB_NAME
import sh.zachwal.button.db.extension.DatabaseExtension
import sh.zachwal.button.db.extension.PASSWORD
import sh.zachwal.button.db.extension.USERNAME

/**
 * Connects the way production does: HikariCP, PGSimpleDataSource, and a SCRAM password. DAO tests bypass all of this
 * by using DriverManager.
 */
@ExtendWith(DatabaseExtension::class)
class HikariModuleTest {

    private val module = HikariModule()

    private fun hikariConfig(container: ButtonPostgresContainer, password: String) = module.hikariConfig(
        mockk<AppConfig> {
            every { dbNameOverride } returns DB_NAME
            every { dbUserOverride } returns USERNAME
            every { dbPasswordOverride } returns password
        }
    ).apply {
        dataSourceProperties.setProperty("serverName", container.host)
        dataSourceProperties.setProperty("portNumber", container.firstMappedPort.toString())
    }

    @Test
    fun `pool connects with a SCRAM password and uses the public schema`(container: ButtonPostgresContainer) {
        (module.dataSource(hikariConfig(container, PASSWORD)) as HikariDataSource).use { dataSource ->
            dataSource.connection.use { connection ->
                assertThat(connection.schema).isEqualTo("public")
                connection.createStatement().executeQuery(
                    "SELECT rolpassword FROM pg_authid WHERE rolname = current_user"
                ).use {
                    it.next()
                    assertThat(it.getString(1)).startsWith("SCRAM-SHA-256$")
                }
            }
        }
    }

    @Test
    fun `wrong password is rejected`(container: ButtonPostgresContainer) {
        val properties = hikariConfig(container, "wrong").dataSourceProperties
        val dataSource = PGSimpleDataSource().apply {
            serverNames = arrayOf(properties.getProperty("serverName"))
            portNumbers = intArrayOf(properties.getProperty("portNumber").toInt())
            databaseName = properties.getProperty("databaseName")
            user = properties.getProperty("user")
            password = properties.getProperty("password")
        }
        val e = assertThrows<java.sql.SQLException> { dataSource.connection.close() }
        assertThat(e.sqlState).isEqualTo("28P01")
    }
}
