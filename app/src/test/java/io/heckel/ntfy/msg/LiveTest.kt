package io.heckel.ntfy.msg

import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import io.heckel.ntfy.db.Metric
import io.heckel.ntfy.db.Notification
import io.heckel.ntfy.db.Progress
import io.heckel.ntfy.db.Repository
import io.heckel.ntfy.db.RepositoryTest.Companion.newNotification
import io.heckel.ntfy.db.RepositoryTest.Companion.newSubscription
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class LiveTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val now = System.currentTimeMillis() / 1000

    @Test
    fun parseLiveMessage() {
        val parser = NotificationParser()
        val live = parser.parse("""{"id":"a","time":1,"event":"message","topic":"t","message":"hi","live_until":20,"countdown":30,"status":"Armed"}""")!!
        assertEquals(20L, live.liveUntil)
        assertEquals(30L, live.countdown)
        assertEquals("Armed", live.status)
        val regular = parser.parse("""{"id":"a","time":1,"event":"message","topic":"t","message":"hi"}""")!!
        assertEquals(0L, regular.liveUntil)
        assertEquals(0L, regular.countdown)
        assertEquals("", regular.status)
    }

    @Test
    fun liveNotificationIsPinnedAndPromoted() {
        val shown = display(live())!!
        assertTrue(shown.flags and android.app.Notification.FLAG_ONGOING_EVENT != 0)
        assertFalse(shown.flags and android.app.Notification.FLAG_AUTO_CANCEL != 0)
        assertTrue(NotificationCompat.isRequestPromotedOngoing(shown))
        assertTrue(shown.timeoutAfter in 590_000..600_000)
    }

    @Test
    fun regularOutdatedOrCompleteNotificationIsNotLive() {
        listOf(live().copy(liveUntil = 0), live().copy(liveUntil = now - 1), live().copy(progress = Progress(4, 4, false))).forEach {
            val shown = display(it)!!
            assertEquals(0, shown.flags and android.app.Notification.FLAG_ONGOING_EVENT)
            assertFalse(NotificationCompat.isRequestPromotedOngoing(shown))
            assertEquals(0L, shown.timeoutAfter)
        }
    }

    @Test
    fun statusBarChipShowsStatusOrCountdownOrProgress() {
        assertEquals("45%", chip(live().copy(progress = Progress(45, 100, false))))
        assertEquals("2/4", chip(live().copy(progress = Progress(2, 4, false))))
        assertNull(chip(live().copy(progress = Progress(0, 0, true))))
        assertNull(chip(live().copy(progress = Progress(2, 4, false), countdown = now + 60))) // System shows the countdown
        assertEquals("Armed", chip(live().copy(status = "Armed", countdown = now + 60)))
    }

    @Test
    fun countdownRunsOnDevice() {
        val shown = display(live().copy(countdown = now + 60))!!
        assertEquals((now + 60) * 1000, shown.`when`)
        assertTrue(shown.extras.getBoolean(NotificationCompat.EXTRA_SHOW_CHRONOMETER))
        assertTrue(shown.extras.getBoolean(NotificationCompat.EXTRA_CHRONOMETER_COUNT_DOWN))
        assertFalse(display(live().copy(countdown = now - 1))!!.extras.getBoolean(NotificationCompat.EXTRA_SHOW_CHRONOMETER))
    }

    @Test
    fun onlyTheEndOfALiveNotificationAlertsAgain() {
        val onlyOnce = android.app.Notification.FLAG_ONLY_ALERT_ONCE
        assertTrue(display(live())!!.flags and onlyOnce != 0)
        assertTrue(display(live())!!.flags and onlyOnce != 0)
        assertEquals(0, display(live().copy(liveUntil = 0))!!.flags and onlyOnce)
        assertTrue(display(live().copy(liveUntil = 0))!!.flags and onlyOnce != 0)
    }

    @Test
    fun swipedAwayNotificationStaysAwayUntilItEnds() {
        val deleteIntent = display(live())!!.deleteIntent
        manager().cancel(ID)
        deleteIntent.send()
        shadowOf(Looper.getMainLooper()).idle()
        // The test application has no manifest receivers registered for it, so hand it over ourselves
        NotificationService.DeleteBroadcastReceiver().onReceive(context, shadowOf(deleteIntent).savedIntent)

        assertNull(display(live()))
        assertNull(display(live()))
        assertNotNull(display(live().copy(liveUntil = 0))) // Done
        assertNotNull(display(live())) // Started again
    }

    @Test
    fun timedOutNotificationMayComeBack() {
        val deleteIntent = display(live().copy(liveUntil = now + 1))!!.deleteIntent
        manager().cancel(ID)
        NotificationService.DeleteBroadcastReceiver().onReceive(context, shadowOf(deleteIntent).savedIntent)
        assertNotNull(display(live()))
    }

    @Test
    fun parseMetrics() {
        val metrics = """[{"label":"Nozzle","value":"215","unit":"°C"},{"label":"Speed","value":"1200"}]"""
        val expected = listOf(Metric("Nozzle", "215", "°C"), Metric("Speed", "1200", null))
        val parser = NotificationParser()
        assertEquals(expected, parser.parse("""{"id":"a","time":1,"event":"message","topic":"t","metrics":$metrics}""")!!.metrics)
        assertEquals(expected, parser.parseMetrics(metrics))
        assertNull(parser.parse("""{"id":"a","time":1,"event":"message","topic":"t"}""")!!.metrics)
        assertNull(parser.parseMetrics(null))
        assertNull(parser.parseMetrics("""[null,{"label":"no value"}]"""))
    }

    @Test
    fun metricsAreNotShownBeforeAndroid17() {
        val shown = display(live().copy(metrics = METRICS, progress = Progress(2, 4, false)))!!
        assertEquals("android.app.Notification\$ProgressStyle", shown.extras.getString(NotificationCompat.EXTRA_TEMPLATE))
        assertEquals("215\u00a0°C", NotificationCompat.getShortCriticalText(shown))
        assertEquals("Hot", chip(live().copy(metrics = METRICS, status = "Hot")))
    }

    @Test
    @Config(sdk = [37])
    fun metricsReplaceProgressOnAndroid17() {
        val shown = display(live().copy(metrics = METRICS, progress = Progress(2, 4, false)))!!
        assertEquals("android.app.Notification\$MetricStyle", shown.extras.getString(NotificationCompat.EXTRA_TEMPLATE))
        assertEquals(2, (NotificationCompat.Style.extractStyleFromNotification(shown) as NotificationCompat.MetricStyle).metrics.size)
    }

    @Test
    fun notificationIsRemovedWhenItExpires() {
        val regular = live().copy(liveUntil = 0, notificationExpiry = now + 60)
        assertTrue(display(regular)!!.timeoutAfter in 50_000..60_000)
        assertTrue(display(live().copy(notificationExpiry = now + 60))!!.timeoutAfter in 50_000..60_000) // Earlier than live
        assertTrue(display(live().copy(notificationExpiry = now + 3600))!!.timeoutAfter in 590_000..600_000) // Later than live
    }

    @Test
    fun expiredNotificationIsNotShown() {
        assertNotNull(display(live()))
        assertNull(display(live().copy(notificationExpiry = now - 1))) // Also removes the one that is showing
    }

    @Test
    fun liveNotificationThatExpiredIsNotDismissed() {
        val soon = System.currentTimeMillis() / 1000 + 1
        val deleteIntent = display(live().copy(notificationExpiry = soon))!!.deleteIntent
        manager().cancel(ID)
        NotificationService.DeleteBroadcastReceiver().onReceive(context, shadowOf(deleteIntent).savedIntent) // On timeout
        assertNotNull(display(live()))
    }

    @Test
    fun parseNotificationExpiry() {
        val parser = NotificationParser()
        assertEquals(20L, parser.parse("""{"id":"a","time":1,"event":"message","topic":"t","expires":10,"notification_expiry":20}""")!!.notificationExpiry)
        assertEquals(0L, parser.parse("""{"id":"a","time":1,"event":"message","topic":"t","expires":10}""")!!.notificationExpiry)
    }

    private fun live(): Notification {
        return newNotification(id = "a", subscriptionId = 1).copy(notificationId = ID, liveUntil = now + 600)
    }

    private fun chip(notification: Notification): String? {
        return NotificationCompat.getShortCriticalText(display(notification)!!)
    }

    private fun display(notification: Notification): android.app.Notification? {
        NotificationService(context).display(newSubscription(id = 1, lastNotificationId = null), notification)
        return manager().activeNotifications.singleOrNull { it.id == ID }?.notification
    }

    private fun manager() = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    companion object {
        private const val ID = 123
        private val METRICS = listOf(Metric("Nozzle", "215", "°C"), Metric("Speed", "1200", null))
    }
}
