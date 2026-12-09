package app.conduit.android.ui

import app.conduit.android.data.AppStrings
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar

class DaySectionTest {
    @Test
    fun bucketsFixedDates() {
        // now = 2026-12-01 12:00:00 local
        val cal = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 1, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val now = cal.timeInMillis
        val sec = 1000L
        // today 09:00
        val todayEpoch = cal.apply { set(Calendar.HOUR_OF_DAY, 9) }.timeInMillis / 1000.0
        // yesterday 10:00
        val yCal = Calendar.getInstance().apply { timeInMillis = now; add(Calendar.DAY_OF_YEAR, -1); set(Calendar.HOUR_OF_DAY, 10); set(Calendar.MINUTE,0); set(Calendar.SECOND,0); set(Calendar.MILLISECOND,0) }
        val yesterdayEpoch = yCal.timeInMillis / 1000.0
        // 3 days ago
        val wCal = Calendar.getInstance().apply { timeInMillis = now; add(Calendar.DAY_OF_YEAR, -3); set(Calendar.HOUR_OF_DAY, 10); set(Calendar.MINUTE,0); set(Calendar.SECOND,0); set(Calendar.MILLISECOND,0) }
        val weekEpoch = wCal.timeInMillis / 1000.0
        // 10 days ago
        val oCal = Calendar.getInstance().apply { timeInMillis = now; add(Calendar.DAY_OF_YEAR, -10); set(Calendar.HOUR_OF_DAY, 10); set(Calendar.MINUTE,0); set(Calendar.SECOND,0); set(Calendar.MILLISECOND,0) }
        val olderEpoch = oCal.timeInMillis / 1000.0

        assertEquals("Today", daySectionLabel(todayEpoch, now))
        assertEquals("Yesterday", daySectionLabel(yesterdayEpoch, now))
        assertEquals("Last 7 days", daySectionLabel(weekEpoch, now))
        assertEquals("Older", daySectionLabel(olderEpoch, now))
    }

    @Test
    fun keysStayStableWhenLabelsAreTranslated() {
        val cal = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 1, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val now = cal.timeInMillis
        val todayEpoch = cal.apply { set(Calendar.HOUR_OF_DAY, 9) }.timeInMillis / 1000.0

        // A Chinese build shows "今天", but the section is still "today", open by default.
        val previous = AppStrings.resolver
        AppStrings.resolver = { english -> if (english == "Today") "今天" else null }
        try {
            assertEquals("today", daySectionKey(todayEpoch, now))
            assertEquals("今天", daySectionLabel(todayEpoch, now))
        } finally {
            AppStrings.resolver = previous
        }
    }
}