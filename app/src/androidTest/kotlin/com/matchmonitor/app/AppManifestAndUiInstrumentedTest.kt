package com.matchmonitor.app

import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppManifestAndUiInstrumentedTest {

    @Test
    fun applicationContext_hasExpectedPackageAndAllowBackupDisabled() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        assertEquals("com.matchmonitor.app", context.packageName)

        val appInfo = context.packageManager.getApplicationInfo(
            context.packageName,
            PackageManager.GET_META_DATA
        )
        val allowBackup = (appInfo.flags and android.content.pm.ApplicationInfo.FLAG_ALLOW_BACKUP) != 0
        assertFalse("android:allowBackup must be false", allowBackup)
        assertTrue(appInfo.packageName == "com.matchmonitor.app")
    }
}
