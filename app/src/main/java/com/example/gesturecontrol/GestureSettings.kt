package com.example.gesturecontrol

import android.content.Context

/** কোন ইশারায় কোন কাজ হবে — ব্যবহারকারী নিজে বদলাতে পারেন। */
enum class GestureAction(val label: String) {
    SCROLL_UP("স্ক্রল আপ · পরের ভিডিও"),
    SCROLL_DOWN("স্ক্রল ডাউন · আগের ভিডিও"),
    LIKE("লাইক (ডাবল-ট্যাপ)"),
    PAUSE_PLAY("পজ / প্লে"),
    MODE_TOGGLE("জেসচার মোড চালু/বন্ধ"),
    NONE("বন্ধ (কিছু হবে না)")
}

enum class Sensitivity(val label: String, val fingerHoldMs: Long, val thumbHoldMs: Long, val cooldownMs: Long) {
    FAST("Fast", 100L, 120L, 400L),
    NORMAL("Normal", 150L, 180L, 550L),
    RELAXED("Relaxed", 280L, 320L, 850L)
}

object GestureSettings {
    private const val PREFS = "gesture_settings"

    private fun key(gesture: HandGesture) = "action_${gesture.name}"

    fun defaultAction(gesture: HandGesture): GestureAction = when (gesture) {
        HandGesture.SCROLL_UP -> GestureAction.SCROLL_UP
        HandGesture.SCROLL_DOWN -> GestureAction.SCROLL_DOWN
        HandGesture.THUMBS_UP -> GestureAction.LIKE
        HandGesture.FIST -> GestureAction.PAUSE_PLAY
        HandGesture.PALM_HOLD -> GestureAction.MODE_TOGGLE
    }

    fun actionFor(context: Context, gesture: HandGesture): GestureAction {
        val saved = prefs(context).getString(key(gesture), null)
        return GestureAction.values().firstOrNull { it.name == saved } ?: defaultAction(gesture)
    }

    fun setAction(context: Context, gesture: HandGesture, action: GestureAction) {
        prefs(context).edit().putString(key(gesture), action.name).apply()
    }

    /** পরের অপশনে যায় (UI-তে ট্যাপ করলে)। */
    fun cycleAction(context: Context, gesture: HandGesture): GestureAction {
        val all = GestureAction.values()
        val next = all[(actionFor(context, gesture).ordinal + 1) % all.size]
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

    fun reset(context: Context) {
        prefs(context).edit().clear().apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
