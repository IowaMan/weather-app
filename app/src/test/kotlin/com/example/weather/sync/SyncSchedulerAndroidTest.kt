package com.example.weather.sync

import android.content.Context
import androidx.work.Configuration
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SyncSchedulerAndroidTest {
    private lateinit var context: Context
    private lateinit var workManager: WorkManager

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().setExecutor(SynchronousExecutor()).build(),
        )
        workManager = WorkManager.getInstance(context)
    }

    @After
    fun tearDown() {
        workManager.cancelAllWork().result.get(10, TimeUnit.SECONDS)
        WorkManagerTestInitHelper.closeWorkDatabase()
    }

    @Test
    fun enabledSettingsSchedulePeriodicNetworkConstrainedWorkAndDisabledSettingsCancelIt() {
        SyncScheduler.apply(context, SyncPolicy.SyncSettings(enabled = true, intervalMinutes = 30))

        val scheduled = workManager.getWorkInfosForUniqueWork(SyncScheduler.UNIQUE_WORK_NAME).get(10, TimeUnit.SECONDS)
        assertEquals(1, scheduled.size)
        assertEquals(WorkInfo.State.ENQUEUED, scheduled.single().state)
        assertEquals(30L, scheduled.single().periodicityInfo?.repeatIntervalMillis?.let { TimeUnit.MILLISECONDS.toMinutes(it) })
        assertEquals(NetworkType.CONNECTED, scheduled.single().constraints.requiredNetworkType)
        assertEquals(WeatherSyncWorker::class.java.name, scheduled.single().tags.first { it == WeatherSyncWorker::class.java.name })

        SyncScheduler.apply(context, SyncPolicy.SyncSettings(enabled = false, intervalMinutes = 30))

        val cancelled = workManager.getWorkInfosForUniqueWork(SyncScheduler.UNIQUE_WORK_NAME).get(10, TimeUnit.SECONDS)
        assertTrue(cancelled.isEmpty() || cancelled.all { it.state == WorkInfo.State.CANCELLED })
    }
}
