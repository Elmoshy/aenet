package com.bat.v2

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Notification disconnect must be treated as a manual stop, not as a recoverable tunnel drop. */
@RunWith(AndroidJUnit4::class)
class ConnectionNotificationReceiverTest {
    @Test
    fun disconnectActionSetsManualStopBeforeStoppingTheEngine() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val previousStopped = Guard.userStopped
        val previousCrashReconnect = Prefs.reconnectAfterCrash
        try {
            Guard.userStopped = false
            Prefs.reconnectAfterCrash = true
            ConnectionNotificationReceiver().onReceive(
                context,
                Intent(context, ConnectionNotificationReceiver::class.java)
                    .setAction(ConnectionNotificationReceiver.ACTION_DISCONNECT)
            )
            assertTrue("notification disconnect is a manual stop", Guard.userStopped)
            assertFalse("manual stop disables reconnect-after-crash", Prefs.reconnectAfterCrash)
        } finally {
            Guard.userStopped = previousStopped
            Prefs.reconnectAfterCrash = previousCrashReconnect
        }
    }
}
