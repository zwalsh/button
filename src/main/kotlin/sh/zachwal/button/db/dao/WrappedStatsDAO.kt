package sh.zachwal.button.db.dao

import org.jdbi.v3.sqlobject.customizer.BindBean
import org.jdbi.v3.sqlobject.statement.SqlBatch
import org.jdbi.v3.sqlobject.statement.SqlQuery
import org.jdbi.v3.sqlobject.transaction.Transaction
import sh.zachwal.button.db.jdbi.WrappedStatsRow

/** The stored Wrapped numbers of years that have ended. */
interface WrappedStatsDAO {

    /** A year's stored stats, empty if it hasn't been stored. */
    @SqlQuery("select * from wrapped_stats where year = :year")
    fun storedStats(year: Int): List<WrappedStatsRow>

    /**
     * Stores all the rows or, if one fails, none of them. Rows already there are kept, so storing a
     * year twice does no harm.
     */
    @Transaction
    @SqlBatch(
        """
            insert into wrapped_stats (
              year, contact_id, press_count, press_rank, press_percentile, unique_days_count,
              unique_days_rank, unique_days_percentile, press_dates, press_date_counts,
              days_by_hour, presses_by_hour, busiest_minute_started_at, busiest_minute_presses,
              texts_triggered, biggest_party_minute, biggest_party_other_contact_ids,
              texts_answered, fastest_answer_millis, people_pressed_with, buddy_contact_id,
              buddy_shared_minutes, longest_streak_days, longest_session_started_at,
              longest_session_millis, total_time_millis, everyone_presses
            ) values (
              :year, :contactId, :pressCount, :pressRank, :pressPercentile, :uniqueDaysCount,
              :uniqueDaysRank, :uniqueDaysPercentile, :pressDates, :pressDateCounts, :daysByHour,
              :pressesByHour, :busiestMinuteStartedAt, :busiestMinutePresses, :textsTriggered,
              :biggestPartyMinute, :biggestPartyOtherContactIds, :textsAnswered,
              :fastestAnswerMillis, :peoplePressedWith, :buddyContactId, :buddySharedMinutes,
              :longestStreakDays, :longestSessionStartedAt, :longestSessionMillis, :totalTimeMillis,
              :everyonePresses
            )
            on conflict (year, contact_id) do nothing
        """
    )
    fun storeStats(@BindBean rows: List<WrappedStatsRow>)
}
