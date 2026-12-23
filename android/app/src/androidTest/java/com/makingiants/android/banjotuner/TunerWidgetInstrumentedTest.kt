package com.makingiants.android.banjotuner

import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TunerWidgetInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    private fun inflateButtons(): List<TextView> {
        lateinit var root: View
        instrumentation.runOnMainSync {
            root = TunerWidget.remoteViews(context).apply(context, FrameLayout(context))
        }
        val row = root as ViewGroup
        return (0 until row.childCount).map { row.getChildAt(it) as TextView }
    }

    @Test
    fun rendersOneButtonPerString() {
        assertEquals(TunerWidget.STRING_LABELS, inflateButtons().map { it.text.toString() })
    }

    private fun awaitOpenedOn(index: Int): Boolean {
        val deadline = SystemClock.uptimeMillis() + 10_000
        while (SystemClock.uptimeMillis() < deadline) {
            var opened = false
            instrumentation.runOnMainSync {
                opened =
                    ActivityLifecycleMonitorRegistry
                        .getInstance()
                        .getActivitiesInStage(Stage.RESUMED)
                        .any { it is EarActivity && EarActivity.parseStringIndex(it.intent) == index }
            }
            if (opened) return true
            SystemClock.sleep(100)
        }
        return false
    }

    @Test
    fun eachButtonOpensTheAppOnItsString() {
        inflateButtons().forEachIndexed { index, button ->
            instrumentation.runOnMainSync { button.performClick() }
            assertTrue("string $index did not open EarActivity", awaitOpenedOn(index))
        }
    }
}
