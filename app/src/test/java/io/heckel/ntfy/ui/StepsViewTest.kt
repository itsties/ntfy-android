package io.heckel.ntfy.ui

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.ContextThemeWrapper
import android.view.View
import androidx.test.core.app.ApplicationProvider
import io.heckel.ntfy.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StepsViewTest {
    @Test
    fun drawsOneSegmentPerStep() {
        assertEquals(listOf(255, 255, 60, 60), segments(value = 2, max = 4))
        assertEquals(listOf(60, 60, 60), segments(value = 0, max = 3))
        assertEquals(20, segments(value = 7, max = 20).size)
        assertEquals(emptyList<Int>(), segments(value = 0, max = 0))
    }

    /** Draws the view, and returns the opacity of each segment, from left to right */
    private fun segments(value: Int, max: Int): List<Int> {
        val context = ContextThemeWrapper(ApplicationProvider.getApplicationContext<Context>(), R.style.AppTheme)
        val view = StepsView(context)
        view.setSteps(value, max)
        view.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val row = (0 until view.width).map { Color.alpha(bitmap.getPixel(it, view.height / 2)) }
        return row.indices.filter { row[it] != 0 && (it == 0 || row[it - 1] == 0) }.map { row[it + 4] }
    }
}
