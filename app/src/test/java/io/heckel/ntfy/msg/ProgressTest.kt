package io.heckel.ntfy.msg

import android.app.Application
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import io.heckel.ntfy.db.Progress
import io.heckel.ntfy.db.RepositoryTest.Companion.newNotification
import io.heckel.ntfy.db.RepositoryTest.Companion.newSubscription
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ProgressTest {
    private val parser = NotificationParser()

    @Test
    fun parseMessageWithProgress() {
        assertEquals(Progress(2, 4, false), parse(""","progress":{"value":2,"max":4}"""))
        assertEquals(Progress(0, 0, true), parse(""","progress":{"value":0,"max":0,"indeterminate":true}"""))
        assertNull(parse(""))
        assertNull(parse(""","progress":{"value":5,"max":4}"""))
        assertNull(parse(""","progress":{"value":0,"max":0}"""))
        assertNull(parse(""","progress":{}"""))
    }

    @Test
    fun parseFirebaseProgress() {
        assertEquals(Progress(45, 100, false), parser.parseProgress("""{"value":45,"max":100}"""))
        assertNull(parser.parseProgress(null))
    }

    @Test
    fun percentAndSteps() {
        assertEquals(99, Progress(1199, 1200, false).percent())
        assertEquals(99, Progress(999_999_999, 1_000_000_000, false).percent()) // Does not overflow
        assertTrue(Progress(2, 4, false).isSteps())
        assertFalse(Progress(45, 100, false).isSteps())
        assertFalse(Progress(4, 4, false).isOngoing())
        assertTrue(Progress(0, 0, true).isOngoing())
    }

    @Test
    fun notificationShowsProgressBar() {
        assertBar(display(Progress(45, 100, false)), value = 45, max = 100, indeterminate = false)
        assertBar(display(Progress(2, 4, false)), value = 2, max = 4, indeterminate = false) // No steps on this version
        assertBar(display(Progress(0, 0, true)), value = 0, max = 0, indeterminate = true)
    }

    @Test
    fun notificationHidesProgressBarIfNoneOrComplete() {
        assertBar(display(null), value = 0, max = 0, indeterminate = false)
        assertBar(display(Progress(100, 100, false)), value = 0, max = 0, indeterminate = false)
    }

    @Test
    @Config(sdk = [36])
    fun notificationShowsStepsOnAndroid16() {
        val steps = display(Progress(2, 4, false))
        assertEquals("android.app.Notification\$ProgressStyle", steps.extras.getString(NotificationCompat.EXTRA_TEMPLATE))
        assertEquals(2, steps.extras.getInt(NotificationCompat.EXTRA_PROGRESS))

        val percent = display(Progress(45, 100, false))
        assertEquals("android.app.Notification\$BigTextStyle", percent.extras.getString(NotificationCompat.EXTRA_TEMPLATE))
        assertBar(percent, value = 45, max = 100, indeterminate = false)

        val complete = display(Progress(4, 4, false))
        assertEquals("android.app.Notification\$BigTextStyle", complete.extras.getString(NotificationCompat.EXTRA_TEMPLATE))
    }

    private fun parse(extra: String): Progress? {
        return parser.parse("""{"id":"a","time":1,"event":"message","topic":"mytopic","message":"hi"$extra}""")!!.progress
    }

    private fun display(progress: Progress?): android.app.Notification {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val notification = newNotification(id = "a", subscriptionId = 1, progress = progress).copy(notificationId = 123)
        NotificationService(context).display(newSubscription(id = 1, lastNotificationId = null), notification)
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        return notificationManager.activeNotifications.single { it.id == 123 }.notification
    }

    private fun assertBar(notification: android.app.Notification, value: Int, max: Int, indeterminate: Boolean) {
        assertEquals(value, notification.extras.getInt(NotificationCompat.EXTRA_PROGRESS))
        assertEquals(max, notification.extras.getInt(NotificationCompat.EXTRA_PROGRESS_MAX))
        assertEquals(indeterminate, notification.extras.getBoolean(NotificationCompat.EXTRA_PROGRESS_INDETERMINATE))
    }
}
