package com.example.gesturecontrol

import com.google.mediapipe.tasks.components.containers.NormalizedLandmark
import kotlin.math.abs
import kotlin.math.hypot

/**
 *
 *
 *
 *
 *  👍 Thumbs Up                      -> THUMBS_UP
 *  ✊ Fist                           -> FIST
 *
 */
class HandGestureDetector {

    var gestureModeEnabled = true
        private set

    //
    var fingerHoldMs = 100L
    var thumbHoldMs = 120L
    var cooldownMs = 400L

    /** When > 0, holding an open palm re-triggers at this interval (volume up). */
    var palmRepeatMs = 0L

    fun toggleMode(): Boolean {
        gestureModeEnabled = !gestureModeEnabled
        return gestureModeEnabled
    }

    private var lastActionAt = 0L
    private var palmStillSince = 0L
    private var lastCenterY = -1f

    //
    private var poseKey = POSE_NONE
    private var poseSince = 0L

    fun onNoHand() {
        palmStillSince = 0L
        lastCenterY = -1f
        poseKey = POSE_NONE
        poseSince = 0L
    }

    fun onLandmarks(lm: List<NormalizedLandmark>, now: Long): HandGesture? {
        if (lm.size < 21) return null
        val wrist = lm[0]

        val index = isExtended(lm[8], lm[6], wrist)
        val middle = isExtended(lm[12], lm[10], wrist)
        val ring = isExtended(lm[16], lm[14], wrist)
        val pinky = isExtended(lm[20], lm[18], wrist)
        val count = listOf(index, middle, ring, pinky).count { it }

        val thumbUp = lm[4].y() < lm[2].y() - 0.04f &&
            dist(lm[4], wrist) > dist(lm[3], wrist) * 1.05f

        //
        val centerY = lm[9].y()
        val movement = if (lastCenterY < 0f) 0f else abs(centerY - lastCenterY)
        lastCenterY = centerY

        val inCooldown = now - lastActionAt < cooldownMs

        //
        if (count == 4 && movement < PALM_STILL_DELTA) {
            if (palmStillSince == 0L) palmStillSince = now
            if (!inCooldown && now - palmStillSince >= PALM_HOLD_MS) {
                palmStillSince = if (palmRepeatMs > 0L) {
                    now - PALM_HOLD_MS + palmRepeatMs
                } else {
                    0L
                }
                lastActionAt = now
                return HandGesture.PALM_HOLD
            }
        } else {
            palmStillSince = 0L
        }

        //
        val key = when {
            thumbUp && count == 0 -> POSE_THUMB
            count == 0 -> POSE_FIST
            index && middle && ring && !pinky -> POSE_THREE
            index && middle && !ring && !pinky -> POSE_TWO
            index && !middle && !ring && !pinky -> POSE_ONE
            else -> POSE_NONE
        }
        if (key != poseKey) {
            poseKey = key
            poseSince = now
        }

        if (!gestureModeEnabled || inCooldown) return null

        val held = now - poseSince
        val gesture = when (key) {
            POSE_FIST -> HandGesture.FIST
            POSE_THUMB -> if (held >= thumbHoldMs) HandGesture.THUMBS_UP else null
            POSE_ONE -> if (held >= fingerHoldMs) HandGesture.SCROLL_UP else null
            POSE_TWO -> if (held >= fingerHoldMs) HandGesture.SCROLL_DOWN else null
            POSE_THREE -> if (held >= THREE_HOLD_MS) HandGesture.THREE_FINGERS else null
            else -> null
        }
        if (gesture != null) lastActionAt = now
        return gesture
    }

    private fun dist(a: NormalizedLandmark, b: NormalizedLandmark): Float =
        hypot((a.x() - b.x()).toDouble(), (a.y() - b.y()).toDouble()).toFloat()

    /** A finger is extended when its tip is farther from the wrist than its middle joint. */
    private fun isExtended(tip: NormalizedLandmark, pip: NormalizedLandmark, wrist: NormalizedLandmark): Boolean =
        dist(tip, wrist) > dist(pip, wrist) * 1.12f

    private companion object {
        const val POSE_NONE = 0
        const val POSE_ONE = 1
        const val POSE_TWO = 2
        const val POSE_THUMB = 3
        const val POSE_FIST = 4
        const val POSE_THREE = 5
        const val THREE_HOLD_MS = 350L

        const val PALM_HOLD_MS = 600L
        const val PALM_STILL_DELTA = 0.012f
    }
}
