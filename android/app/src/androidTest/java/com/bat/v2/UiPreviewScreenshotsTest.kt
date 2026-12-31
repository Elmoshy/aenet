package com.bat.v2

import android.app.UiAutomation
import android.graphics.Bitmap
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bat.v2.core.Server
import dev.dev7.lib.v2ray.utils.V2rayConstants
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import android.content.res.Configuration
import android.os.LocaleList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Captures non-networking UI states for the manually dispatched preview workflow. */
@RunWith(AndroidJUnit4::class)
class UiPreviewScreenshotsTest {
    @Test
    fun captureServerScreenStates() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val locale = InstrumentationRegistry.getArguments().getString("locale") ?: "en"
        val profile = InstrumentationRegistry.getArguments().getString("profile") ?: locale
        val originalConfig = Configuration(context.resources.configuration)
        val originalLocale = Locale.getDefault()
        applyLocale(context.resources, locale)
        val store = Store(context)
        val servers = listOf(
            Server(
                id = "preview-server-1",
                name = "AE-MAX Preview",
                protocol = "trojan",
                address = "192.0.2.1",
                port = 8443,
                secret = "preview-only-not-a-credential",
                network = "ws",
                security = "tls",
                vcn = "preview.example"
            ),
            Server(
                id = "preview-server-2",
                name = "DE-2 19M",
                protocol = "vless",
                address = "198.51.100.2",
                port = 443,
                secret = "preview-only-not-a-credential",
                network = "tcp",
                security = "tls"
            ),
            Server(
                id = "preview-server-3",
                name = "A very long preview server name to test truncation",
                protocol = "trojan",
                address = "203.0.113.3",
                port = 443,
                secret = "preview-only-not-a-credential",
                network = "ws",
                security = "tls"
            )
        )
        val output = File(context.getExternalFilesDir(null), "ui-preview").apply {
            mkdirs()
        }
        store.save(servers)
        store.selectedId = servers.first().id
        resetGuard()

        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                assertTrue("unverified certificates default on", Prefs.allowUnverified)
                assertTrue("automatic certificate pinning defaults on", Prefs.autoPin)
                val expectedDirection = if (locale == "ar") View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
                assertEquals("localized direction for $locale", expectedDirection, activity.window.decorView.layoutDirection)
                val recycler = activity.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.rv)
                assertTrue("server list should show rows", recycler.childCount > 0)
                val firstDot = recycler.getChildAt(0).findViewById<View>(R.id.certDot)
                val secondDot = recycler.getChildAt(1).findViewById<View>(R.id.certDot)
                assertNotNull("verified TLS servers should show a certificate dot", firstDot)
                assertNotNull("unverified TLS servers should show a certificate dot", secondDot)
                assertEquals(View.VISIBLE, firstDot.visibility)
                assertEquals(View.VISIBLE, secondDot.visibility)
                assertEquals(context.getColor(R.color.ok), (firstDot.background as GradientDrawable).color?.defaultColor)
                assertEquals(context.getColor(R.color.warn), (secondDot.background as GradientDrawable).color?.defaultColor)
                assertTrue("certificate dots should retain accessible state descriptions",
                    !firstDot.contentDescription.isNullOrBlank() && !secondDot.contentDescription.isNullOrBlank())
                for (index in 0 until recycler.childCount) {
                    val row = recycler.getChildAt(index)
                    val actions = row.findViewById<View>(R.id.rowActions)
                    val details = row.findViewById<View>(R.id.serverDetails)
                    val certDot = row.findViewById<View>(R.id.certDot)
                    assertNotNull("row actions should exist for each visible server", actions)
                    assertNotNull("TLS certificate dot view should exist", certDot)
                    assertEquals("actions stay visible when the row is not expanded", View.VISIBLE, actions.visibility)
                    assertTrue("actions should sit directly after the server details", actions.top >= details.bottom)
                }
            }
            instrumentation.waitForIdleSync()
            saveScreen(instrumentation.uiAutomation, output, "$profile-disconnected.png")

            scenario.onActivity { activity ->
                Guard.state = V2rayConstants.CONNECTION_STATES.CONNECTED
                Guard.currentId = servers.first().id
                Guard.health = 1
                Guard.duration = "00:00:08"
                Guard.down = "0.0 B/s"
                Guard.up = "0.0 B/s"
                Guard.pings[servers.first().id] = 414L
                val render = MainActivity::class.java.getDeclaredMethod("render")
                render.isAccessible = true
                render.invoke(activity)
                assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.tvSub).visibility)
                assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.tvRoute).visibility)
                assertEquals("ws/tls", activity.findViewById<android.widget.TextView>(R.id.tvRoute).text.toString())
                assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.metricsLeft).visibility)
                assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.metricsRight).visibility)
                val left = activity.findViewById<View>(R.id.metricsLeft)
                val power = activity.findViewById<View>(R.id.btnPower)
                val right = activity.findViewById<View>(R.id.metricsRight)
                assertTrue("download and upload stay left of Connect", left.right <= power.left)
                assertTrue("ping and duration stay right of Connect", right.left >= power.right)
            }
            instrumentation.waitForIdleSync()
            saveScreen(instrumentation.uiAutomation, output, "$profile-connected.png")

            scenario.onActivity { activity ->
                assertTrue(activity.findViewById<View>(R.id.btnMore).performClick())
                val drawer = activity.findViewById<androidx.drawerlayout.widget.DrawerLayout>(R.id.drawerRoot)
                assertTrue("hamburger should open the right-side drawer", drawer.isDrawerOpen(Gravity.RIGHT))
                val navigation = activity.findViewById<com.google.android.material.navigation.NavigationView>(R.id.navigationView)
                assertEquals(Gravity.RIGHT, (navigation.layoutParams as androidx.drawerlayout.widget.DrawerLayout.LayoutParams).gravity)
                val pingButton = activity.findViewById<View>(R.id.btnPing)
                val menuButton = activity.findViewById<View>(R.id.btnMore)
                assertTrue("hamburger remains on the physical right", menuButton.left > pingButton.left)
                val homeItem = navigation.menu.findItem(R.id.nav_home)
                assertTrue("Home is the first section", navigation.menu.getItem(0).itemId == R.id.nav_home)
                assertEquals(if (locale == "ar") "الرئيسية" else "Home", homeItem.title.toString())
                assertTrue(homeItem.isChecked)
                assertTrue(navigation.menu.findItem(R.id.nav_subscriptions).isVisible)
                assertTrue(navigation.menu.findItem(R.id.nav_diagnose).isVisible)
                assertTrue(navigation.menu.findItem(R.id.nav_settings).isVisible)
                assertTrue(navigation.menu.findItem(R.id.action_about).isVisible)
            }
            instrumentation.waitForIdleSync()
            saveScreen(instrumentation.uiAutomation, output, "$profile-drawer.png")

            scenario.onActivity { activity ->
                val navigation = activity.findViewById<com.google.android.material.navigation.NavigationView>(R.id.navigationView)
                navigation.menu.performIdentifierAction(R.id.nav_home, 0)
                assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.pageServers).visibility)
                navigation.menu.performIdentifierAction(R.id.nav_settings, 0)
                assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.pageSettings).visibility)
                assertTrue("brand is clickable", activity.findViewById<View>(R.id.brandHome).isClickable)
                activity.findViewById<View>(R.id.brandHome).performClick()
                assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.pageServers).visibility)
                assertEquals(View.GONE, activity.findViewById<View>(R.id.pageSettings).visibility)
                assertTrue(navigation.menu.findItem(R.id.nav_home).isChecked)
            }

            if (profile.startsWith("small")) {
                scenario.onActivity { activity ->
                    val navigation = activity.findViewById<com.google.android.material.navigation.NavigationView>(R.id.navigationView)
                    navigation.menu.performIdentifierAction(R.id.nav_settings, 0)
                }
                instrumentation.waitForIdleSync()
                saveScreen(instrumentation.uiAutomation, output, "$profile-settings.png")
                var languageDialog: androidx.appcompat.app.AlertDialog? = null
                scenario.onActivity { activity -> languageDialog = LanguageSettings.show(activity) }
                instrumentation.waitForIdleSync()
                saveScreen(instrumentation.uiAutomation, output, "$profile-language-picker.png")
                scenario.onActivity { languageDialog?.dismiss() }
            }
        } finally {
            scenario.close()
            store.save(emptyList())
            store.selectedId = null
            resetGuard()
            context.resources.updateConfiguration(originalConfig, context.resources.displayMetrics)
            Locale.setDefault(originalLocale)
        }
    }

    private fun applyLocale(resources: android.content.res.Resources, language: String) {
        val config = Configuration(resources.configuration)
        val locale = Locale.forLanguageTag(if (language == "ar") "ar-EG" else "en-US")
        config.setLocales(LocaleList(locale))
        Locale.setDefault(locale)
        resources.updateConfiguration(config, resources.displayMetrics)
    }

    private fun saveScreen(automation: UiAutomation, output: File, name: String) {
        val image = automation.takeScreenshot()
        assertNotNull("screenshot should be captured", image)
        val file = File(output, name)
        FileOutputStream(file).use { stream ->
            image!!.compress(Bitmap.CompressFormat.PNG, 100, stream)
        }
        image?.recycle()
        assertTrue("screenshot should be non-empty", file.length() > 0)
    }

    private fun resetGuard() {
        Guard.state = V2rayConstants.CONNECTION_STATES.DISCONNECTED
        Guard.currentId = null
        Guard.health = 0
        Guard.duration = ""
        Guard.down = ""
        Guard.up = ""
        Guard.userStopped = true
        Prefs.reconnectAfterCrash = false
        Guard.pings.clear()
        Guard.onChange = null
    }
}
