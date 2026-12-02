package com.premraj.notiflow.wellbeing

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.premraj.notiflow.wellbeing.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WellbeingDatabaseTest {
    @Test fun refreshingDayReplacesOldIntervalsAndClearRemovesDeviceEvents() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), WellbeingDatabase::class.java).build()
        try {
            val dao = db.dao()
            dao.replaceDay(DailyStats("day1", 0, 100, 10), listOf(UsageSession("old", 0, 10)))
            dao.replaceDay(DailyStats("day2", 100, 200, 10), listOf(UsageSession("tomorrow", 100, 110)))
            dao.replaceDay(DailyStats("day1", 0, 100, 20), listOf(UsageSession("new", 20, 40)))
            assertEquals(listOf("new", "tomorrow"), dao.sessions(0, 200).map { it.packageName })
            dao.record(DeviceEvent(25, "UNLOCK"))
            dao.record(DeviceEvent(25, "UNLOCK"))
            assertEquals(1, dao.deviceEvents(0, 100).size)
            dao.clear()
            assertTrue(dao.sessions(0, 200).isEmpty())
            assertTrue(dao.deviceEvents(0, 200).isEmpty())
        } finally { db.close() }
    }
    @Test fun categoryAndConsentPersistInDataStore() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = WellbeingSettings(context)
        val before = settings.consent()
        val beforeCategory = settings.category("test.synthetic", com.premraj.notiflow.wellbeing.domain.AppCategory.OTHER)
        try {
            settings.setConsent(true)
            settings.setCategory("test.synthetic", com.premraj.notiflow.wellbeing.domain.AppCategory.EDUCATION)
            val reopened = WellbeingSettings(context)
            assertTrue(reopened.consent())
            assertEquals(com.premraj.notiflow.wellbeing.domain.AppCategory.EDUCATION,
                reopened.category("test.synthetic", com.premraj.notiflow.wellbeing.domain.AppCategory.OTHER))
        } finally {
            settings.setConsent(before)
            settings.setCategory("test.synthetic", beforeCategory)
        }
    }
}
