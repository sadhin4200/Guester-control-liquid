package com.example.gesturecontrol

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent

/** Performs automatic swipes and taps on the screen. */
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

    /** Swipes up to move to the next item. */
    fun swipeUp() = swipe(screenW / 2f, screenH * 0.78f, screenW / 2f, screenH * 0.22f, 90L)

    /** Swipes down to move to the previous item. */
    fun swipeDown() = swipe(screenW / 2f, screenH * 0.22f, screenW / 2f, screenH * 0.78f, 90L)

    fun tapCenter() = tap(screenW / 2f, screenH / 2f)

    fun tapAt(x: Float, y: Float) = tap(x, y)

    /** Types into the focused text field, if any. */
    fun typeText(text: String) {
        val node = rootInActiveWindow?.findFocus(
            android.view.accessibility.AccessibilityNodeInfo.FOCUS_INPUT) ?: return
        val args = android.os.Bundle().apply {
            putCharSequence(
                android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                text)
        }
        node.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun goBack() {
        performGlobalAction(GLOBAL_ACTION_BACK)
    }

    fun doubleTapCenter() {
        val x = screenW / 2f
        val y = screenH / 2f
        tap(x, y)
        handler.postDelayed({ tap(x, y) }, 130L)
    }

    // Accurate drag: one continuous stroke, continued segment by segment.
    private var dragStroke: GestureDescription.StrokeDescription? = null
    private var dragX = 0f
    private var dragY = 0f

    fun dragStart(x: Float, y: Float) {
        dragX = x; dragY = y
        val path = Path().apply { moveTo(x, y); lineTo(x + 1f, y + 1f) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 16L, true)
        dragStroke = stroke
        dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    fun dragMove(x: Float, y: Float) {
        val prev = dragStroke ?: return
        val path = Path().apply { moveTo(dragX, dragY); lineTo(x, y) }
        val stroke = prev.continueStroke(path, 0L, 16L, true)
        dragStroke = stroke; dragX = x; dragY = y
        dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    fun dragEnd(x: Float, y: Float) {
        val prev = dragStroke ?: return
        val path = Path().apply { moveTo(dragX, dragY); lineTo(x, y) }
        val stroke = prev.continueStroke(path, 0L, 16L, false)
        dragStroke = null
        dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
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
