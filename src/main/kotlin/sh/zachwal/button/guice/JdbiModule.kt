package sh.zachwal.button.guice

import com.google.inject.AbstractModule
import com.google.inject.Provides
import com.google.inject.Singleton
import org.jdbi.v3.core.Jdbi
import org.jdbi.v3.core.kotlin.KotlinPlugin
import org.jdbi.v3.postgres.PostgresPlugin
import org.jdbi.v3.sqlobject.kotlin.KotlinSqlObjectPlugin
import org.jdbi.v3.sqlobject.kotlin.onDemand
import sh.zachwal.button.db.dao.ContactDAO
import sh.zachwal.button.db.dao.ContactPressCountDAO
import sh.zachwal.button.db.dao.ContactTokenDAO
import sh.zachwal.button.db.dao.DailyPressersDAO
import sh.zachwal.button.db.dao.DailyStatsDAO
import sh.zachwal.button.db.dao.NotificationDAO
import sh.zachwal.button.db.dao.PressDAO
import sh.zachwal.button.db.dao.SentMessageDAO
import sh.zachwal.button.db.dao.SessionDAO
import sh.zachwal.button.db.dao.UserDAO
import sh.zachwal.button.db.dao.UserRoleDAO
import sh.zachwal.button.db.dao.WrappedDAO
import sh.zachwal.button.db.dao.WrappedStatsDAO
import java.time.LocalDate
import javax.sql.DataSource

class JdbiModule : AbstractModule() {

    @Provides
    @Singleton
    fun jdbi(ds: DataSource): Jdbi {
        return Jdbi.create(ds).installPlugin(KotlinPlugin())
            .installPlugin(PostgresPlugin())
            .installPlugin(KotlinSqlObjectPlugin())
            // PostgresPlugin only covers arrays of simpler types
            .registerArrayType(LocalDate::class.java, "date")
    }

    @Provides
    fun userDao(jdbi: Jdbi): UserDAO = jdbi.onDemand()

    @Provides
    fun sessionDao(jdbi: Jdbi): SessionDAO = jdbi.onDemand()

    @Provides
    fun roleDao(jdbi: Jdbi): UserRoleDAO = jdbi.onDemand()

    @Provides
    fun pressDao(jdbi: Jdbi): PressDAO = jdbi.onDemand()

    @Provides
    fun contactDao(jdbi: Jdbi): ContactDAO = jdbi.onDemand()

    @Provides
    fun sentMessageDao(jdbi: Jdbi): SentMessageDAO = jdbi.onDemand()

    @Provides
    fun notificationDao(jdbi: Jdbi): NotificationDAO = jdbi.onDemand()

    @Provides
    fun contactTokenDao(jdbi: Jdbi): ContactTokenDAO = jdbi.onDemand()

    @Provides
    fun wrappedDao(jdbi: Jdbi): WrappedDAO = jdbi.onDemand()

    @Provides
    fun wrappedStatsDao(jdbi: Jdbi): WrappedStatsDAO = jdbi.onDemand()

    @Provides
    fun contactPressCountDao(jdbi: Jdbi): ContactPressCountDAO = jdbi.onDemand()

    @Provides
    fun dailyStatsDao(jdbi: Jdbi): DailyStatsDAO = jdbi.onDemand()

    @Provides
    fun dailyPressersDao(jdbi: Jdbi): DailyPressersDAO = jdbi.onDemand()
}
