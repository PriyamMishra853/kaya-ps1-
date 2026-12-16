package com.kaya.scamshield

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PrivacyManifestGuardTest {

    @Test
    fun `manifest strictly omits internet permissions and disables cloud backup`() {
        val manifestFile = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml")
        ).firstOrNull { it.exists() } ?: error("AndroidManifest.xml not found in test working dir")

        val rawXml = manifestFile.readText(Charsets.UTF_8)
        val xmlWithoutComments = Regex("""<!--.*?-->""", RegexOption.DOT_MATCHES_ALL).replace(rawXml, "")
        assertFalse(
            "APK must never declare android.permission.INTERNET",
            xmlWithoutComments.contains("android.permission.INTERNET")
        )
        assertFalse(
            "APK must never declare android.permission.ACCESS_NETWORK_STATE",
            xmlWithoutComments.contains("android.permission.ACCESS_NETWORK_STATE")
        )
        assertTrue(
            "APK must explicitly disable cloud backup (allowBackup=false)",
            xmlWithoutComments.contains("""android:allowBackup="false"""")
        )
        assertFalse(
            "APK must omit SEND_SMS to prevent Play Protect sideload fraud blocks",
            xmlWithoutComments.contains("android.permission.SEND_SMS")
        )
        assertTrue(
            "APK must declare READ_PHONE_STATE for call lifecycle HAL re-binding",
            xmlWithoutComments.contains("android.permission.READ_PHONE_STATE")
        )
        assertTrue(
            "APK must declare FOREGROUND_SERVICE_MICROPHONE",
            xmlWithoutComments.contains("android.permission.FOREGROUND_SERVICE_MICROPHONE")
        )
        assertFalse(
            "APK must omit BIND_ACCESSIBILITY_SERVICE to avoid Play Protect sideload fraud blocks",
            xmlWithoutComments.contains("android.permission.BIND_ACCESSIBILITY_SERVICE")
        )
    }
}
