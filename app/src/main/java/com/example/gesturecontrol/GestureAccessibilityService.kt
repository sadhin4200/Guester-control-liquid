package com.example.gesturecontrol

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent

/** স্ক্রিনে স্বয়ংক্রিয়ভাবে সোয়াইপ ও ট্যাপ করে। */
class GestureAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: GestureAccessibilityService? = null
            private set
        val isRunning: Boolean get() = instance != null
    }

    private val handler = Handler(Looper.getMainLooper())

    private val screenW: Float get() = resources.displayMetrics.widthPixels.toFloat()
    private val screenH: Float get() = resources.displayMetrics.heightPixels.toFloat()

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    /** আঙুল নিচ থেকে উপরে টানে -> পরের ভিডিও */
    fun swipeUp() = swipe(screenW / 2f, screenH * 0.78f, screenW / 2f, screenH * 0.22f, 90L)

    /** আঙুল উপর থেকে নিচে টানে -> আগের ভিডিও */
    fun swipeDown() = swipe(screenW / 2f, screenH * 0.22f, screenW / 2f, screenH * 0.78f, 90L)

    fun tapCenter() = tap(screenW / 2f, screenH / 2f)

    fun doubleTapCenter() {
        val x = screenW / 2f
        val y = screenH / 2f
        tap(x, y)
        handler.postDelayed({ tap(x, y) }, 130L)
    }

    private fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, duration: Long) {
        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        dispatch(path, duration)
    }

    private fun tap(x: Float, y: Float) {
        val path = Path().apply {
            moveTo(x, y)
            lineTo(x + 1f, y + 1f)
        }
        dispatch(path, 40L)
    }

    private fun dispatch(path: Path, duration: Long) {
        val stroke = GestureDescription.StrokeDescription(path, 0L, duration)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        dispatchGesture(gesture, null, null)
    }
}
