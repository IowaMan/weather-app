package com.example.weather.data

import android.Manifest
import android.content.pm.PackageManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlinx.coroutines.runBlocking

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ForegroundLocationResolverAndroidTest {
    @Test
    fun deniedLocationPermissionFailsBeforeRequestingLocation() = runBlocking {
        val context = RuntimeEnvironment.getApplication()

        assertEquals(
            PackageManager.PERMISSION_DENIED,
            context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION),
        )
        assertEquals(
            PackageManager.PERMISSION_DENIED,
            context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION),
        )

        val failure = runCatching { ForegroundLocationResolver(context).resolve() }.exceptionOrNull()

        assertTrue(failure is SecurityException)
        assertEquals("Location permission was not granted.", failure?.message)
    }
}
