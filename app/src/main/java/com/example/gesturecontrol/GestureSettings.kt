package com.example.gesturecontrol

import android.content.Context

/** User-customizable mapping from gestures to actions. */
enum class GestureAction(val label: String) {
    SCROLL_UP("Scroll Up · Next"),
    SCROLL_DOWN("Scroll Down · Previous"),
    LIKE("Like (Double Tap)"),
    PAUSE_PLAY("Pause / Play"),
    MODE_TOGGLE("Gesture Mode On/Off"),
    VOLUME_UP("Volume Up (Hold)"),
    VOLUME_DOWN("Volume Down (Hold)"),
    NONE("Disabled (No Action)")
}

enum class Sensitivity(val label: String, val fingerHoldMs: Long, val thumbHoldMs: Long, val cooldownMs: Long) {
    FAST("Fast", 100L, 120L, 400L),
    NORMAL("Normal", 150L, 180L, 550L),
    RELAXED("Relaxed", 280L, 320L, 850L)
}

enum class ControlMode(val label: String) {
    GESTURE("Gesture Mode"),
    CURSOR("Cursor Mode")
}

object GestureSettings {
    private const val PREFS = "gesture_settings"

    private fun key(gesture: HandGesture) = "action_${gesture.name}"

    fun defaultAction(gesture: HandGesture): GestureAction = when (gesture) {
        HandGesture.SCROLL_UP -> GestureAction.SCROLL_UP
        HandGesture.SCROLL_DOWN -> GestureAction.SCROLL_DOWN
        HandGesture.THUMBS_UP -> GestureAction.LIKE
        HandGesture.FIST -> GestureAction.PAUSE_PLAY
        HandGesture.PALM_HOLD -> GestureAction.VOLUME_UP
        HandGesture.THREE_FINGERS -> GestureAction.VOLUME_DOWN
    }

    fun actionFor(context: Context, gesture: HandGesture): GestureAction {
        val saved = prefs(context).getString(key(gesture), null)
        val action = GestureAction.values().firstOrNull { it.name == saved } ?: defaultAction(gesture)
        // The palm gesture no longer toggles gesture mode; it raises the volume.
        return if (gesture == HandGesture.PALM_HOLD && action == GestureAction.MODE_TOGGLE) {
            GestureAction.VOLUME_UP
        } else {
            action
        }
    }

    fun setAction(context: Context, gesture: HandGesture, action: GestureAction) {
        prefs(context).edit().putString(key(gesture), action.name).apply()
    }

    /** Cycles to the next option when tapped in the UI. */
    fun cycleAction(context: Context, gesture: HandGesture): GestureAction {
        val all = GestureAction.values().filter { it != GestureAction.MODE_TOGGLE }
        val current = actionFor(context, gesture)
        val next = all[(all.indexOf(current).coerceAtLeast(0) + 1) % all.size]
        setAction(context, gesture, next)
        return next
    }

    fun sensitivity(context: Context): Sensitivity {
        val saved = prefs(context).getString("sensitivity", null)
        return Sensitivity.values().firstOrNull { it.name == saved } ?: Sensitivity.FAST
    }

    fun cycleSensitivity(context: Context): Sensitivity {
        val all = Sensitivity.values()
        val next = all[(sensitivity(context).ordinal + 1) % all.size]
        prefs(context).edit().putString("sensitivity", next.name).apply()
        return next
    }

    fun controlMode(context: Context): ControlMode {
        val saved = prefs(context).getString("control_mode", null)
        return ControlMode.values().firstOrNull { it.name == saved } ?: ControlMode.GESTURE
    }

    fun cycleControlMode(context: Context): ControlMode {
        val next = if (controlMode(context) == ControlMode.GESTURE) {
            ControlMode.CURSOR
        } else {
            ControlMode.GESTURE
        }
        prefs(context).edit().putString("control_mode", next.name).apply()
        return next
    }

    fun reset(context: Context) {
        val mode = controlMode(context)
        prefs(context).edit().clear().putString("control_mode", mode.name).apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
