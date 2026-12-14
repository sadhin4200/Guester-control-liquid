package com.example.gesturecontrol

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.PixelFormat
import android.media.AudioManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Size
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.view.View
import android.widget.TextView
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.hypot

/**
 *
 *
 */
class CameraService : LifecycleService() {

    companion object {
        const val ACTION_STOP = "com.example.gesturecontrol.STOP"
        private const val CHANNEL_ID = "gesture_control"
        private const val NOTIFICATION_ID = 42
        private const val FRAME_INTERVAL_MS = 8L       // ~120 fps cap for ultra-fast cursor
        private const val INFERENCE_TIMEOUT_MS = 1000L // safety reset if a result is lost

        @Volatile var isRunning = false
        @Volatile var statusText = "Stopped"
        @Volatile var lastGestureLabel = "—"
        @Volatile var lastGestureAt = 0L
        @Volatile var gestureCount = 0
        @Volatile var startedAt = 0L
    }

    private val detector = HandGestureDetector()
    private val main = Handler(Looper.getMainLooper())
    private lateinit var cameraExecutor: ExecutorService

    private var handLandmarker: HandLandmarker? = null
    private var cameraProvider: ProcessCameraProvider? = null
    @Volatile private var paused = false
    private var started = false

    // Fast path: one inference at a time, capped frame rate, no queue build-up.
    @Volatile private var inferenceInFlight = false
    @Volatile private var inferenceStartedAt = 0L
    private var lastFrameAt = 0L

    private var windowManager: WindowManager? = null
    private var pill: TextView? = null
    private var pillParams: WindowManager.LayoutParams? = null
    private var pillOverride: String? = null

    // Cursor mode state
    private var cursor: View? = null
    private var cursorParams: WindowManager.LayoutParams? = null
    private var cursorX = -1f
    private var cursorY = -1f
    private var cursorPose = 0
    private var cursorPoseSince = 0L
    private var cursorPoseFired = false
    private var cursorActive = true
    private var dragging = false
    private var fistStillSince = 0L
    private var lastFistX = -1f
    private var lastFistY = -1f

    override fun onCreate() {
        super.onCreate()
        cameraExecutor = Executors.newSingleThreadExecutor()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        startForegroundWithNotification()
        if (!started) {
            started = true
            startEverything()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        startedAt = 0L
        statusText = "Stopped"
        main.removeCallbacksAndMessages(null)
        removePill()
        removeCursor()
        try { cameraProvider?.unbindAll() } catch (_: Exception) {}
        try { handLandmarker?.close() } catch (_: Exception) {}
        handLandmarker = null
        cameraExecutor.shutdown()
        super.onDestroy()
    }

    // ----------------------------------------------------------------

    private fun startEverything() {
        isRunning = true
        gestureCount = 0
        startedAt = SystemClock.elapsedRealtime()
        statusText = "Starting camera…"
        showPill()
        cameraExecutor.execute {
            try {
                handLandmarker = createHandLandmarker()
                main.post { startCamera() }
            } catch (e: Exception) {
                statusText = "Model failed to load: ${e.message}"
                main.post { stopSelf() }
            }
        }
    }

    private fun createHandLandmarker(): HandLandmarker {
        return try {
            buildLandmarker(Delegate.GPU)
        } catch (_: Exception) {
            buildLandmarker(Delegate.CPU)
        }
    }

    private fun buildLandmarker(delegate: Delegate): HandLandmarker {
        val base = BaseOptions.builder()
            .setModelAssetPath("hand_landmarker.task")
            .setDelegate(delegate)
            .build()
        val options = HandLandmarker.HandLandmarkerOptions.builder()
            .setBaseOptions(base)
            .setRunningMode(RunningMode.LIVE_STREAM)
            .setNumHands(1)
            .setMinHandDetectionConfidence(0.5f)
            .setMinHandPresenceConfidence(0.5f)
            .setMinTrackingConfidence(0.5f)
            .setResultListener { result, _ -> onHandResult(result) }
            .setErrorListener { e -> inferenceInFlight = false; statusText = "Error: ${e.message}" }
            .build()
        return HandLandmarker.createFromOptions(this, options)
    }

    @Suppress("DEPRECATION")
    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                val provider = future.get()
                cameraProvider = provider
                val analysis = ImageAnalysis.Builder()
                    .setTargetResolution(Size(480, 360))
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .build()
                analysis.setAnalyzer(cameraExecutor) { proxy -> analyse(proxy) }
                provider.unbindAll()
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, analysis)
                statusText = "Active — Show your hand"
            } catch (e: Exception) {
                statusText = "Camera failed to start: ${e.message}"
                stopSelf()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    // ----------------------------------------------------------------

    private fun analyse(proxy: ImageProxy) {
        try {
            val now = SystemClock.uptimeMillis()
            if (paused) return
            if (now - lastFrameAt < FRAME_INTERVAL_MS) return
            if (inferenceInFlight && now - inferenceStartedAt < INFERENCE_TIMEOUT_MS) return
            val landmarker = handLandmarker ?: return
            lastFrameAt = now
            inferenceInFlight = true
            inferenceStartedAt = now
            val bitmap = toBitmap(proxy)
            if (bitmap == null) {
                inferenceInFlight = false
                return
            }
            val image = BitmapImageBuilder(bitmap).build()
            landmarker.detectAsync(image, now)
        } catch (e: Exception) {
            inferenceInFlight = false
            statusText = "Error: ${e.message}"
        } finally {
            proxy.close()
        }
    }

    private fun toBitmap(proxy: ImageProxy): Bitmap? {
        val plane = proxy.planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowPadding = plane.rowStride - pixelStride * proxy.width
        val padded = Bitmap.createBitmap(
            proxy.width + rowPadding / pixelStride, proxy.height, Bitmap.Config.ARGB_8888
        )
        buffer.rewind()
        padded.copyPixelsFromBuffer(buffer)
        val cropped = if (rowPadding == 0) padded
        else Bitmap.createBitmap(padded, 0, 0, proxy.width, proxy.height)

        val rotation = proxy.imageInfo.rotationDegrees
        if (rotation == 0) return cropped
        val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
        val rotated = Bitmap.createBitmap(cropped, 0, 0, cropped.width, cropped.height, matrix, true)
        if (rotated !== cropped) cropped.recycle()
        if (cropped !== padded) padded.recycle()
        return rotated
    }

    private fun onHandResult(result: HandLandmarkerResult) {
        inferenceInFlight = false
        if (paused) return
        val hands = result.landmarks()
        if (hands.isEmpty()) {
            detector.onNoHand()
            cursorPose = 0
            return
        }
        when (GestureSettings.controlMode(this)) {
            ControlMode.CURSOR -> { hideKeyboard(); onCursorFrame(hands[0]); return }
            ControlMode.KEYBOARD -> { removeCursor(); onKeyboardFrame(hands); return }
            ControlMode.GESTURE -> hideKeyboard()
        }
        removeCursor()
        //
        val sensitivity = GestureSettings.sensitivity(this)
        detector.fingerHoldMs = sensitivity.fingerHoldMs
        detector.thumbHoldMs = sensitivity.thumbHoldMs
        detector.cooldownMs = sensitivity.cooldownMs
        detector.palmRepeatMs =
            if (GestureSettings.actionFor(this, HandGesture.PALM_HOLD) == GestureAction.VOLUME_UP) {
                450L
            } else {
                0L
            }

        val gesture = detector.onLandmarks(hands[0], SystemClock.uptimeMillis()) ?: return
        val accessibility = GestureAccessibilityService.instance
        val icon = when (gesture) {
            HandGesture.SCROLL_UP -> "☝️"
            HandGesture.SCROLL_DOWN -> "✌️"
            HandGesture.THUMBS_UP -> "👍"
            HandGesture.FIST -> "✊"
            HandGesture.PALM_HOLD -> "✋"
            HandGesture.THREE_FINGERS -> "🤟"
        }
        //
        when (val action = GestureSettings.actionFor(this, gesture)) {
            GestureAction.SCROLL_UP -> { accessibility?.swipeUp(); announce("$icon ${action.label}") }
            GestureAction.SCROLL_DOWN -> { accessibility?.swipeDown(); announce("$icon ${action.label}") }
            GestureAction.LIKE -> { accessibility?.doubleTapCenter(); announce("$icon ${action.label}") }
            GestureAction.PAUSE_PLAY -> { accessibility?.tapCenter(); announce("$icon ${action.label}") }
            GestureAction.VOLUME_UP -> {
                val audio = getSystemService(AudioManager::class.java)
                audio?.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    AudioManager.ADJUST_RAISE,
                    AudioManager.FLAG_SHOW_UI
                )
                announce("$icon Volume Up")
            }
            GestureAction.VOLUME_DOWN -> {
                val audio = getSystemService(AudioManager::class.java)
                audio?.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    AudioManager.ADJUST_LOWER,
                    AudioManager.FLAG_SHOW_UI
                )
                announce("$icon Volume Down")
            }
            GestureAction.MODE_TOGGLE -> {
                val on = detector.toggleMode()
                announce("$icon Gesture mode ${if (on) "On" else "Off"}")
            }
            GestureAction.NONE -> announce("$icon is disabled")
        }
        if (accessibility == null && gesture != HandGesture.PALM_HOLD) {
            statusText = "Accessibility service is off — enable it in Settings"
        }
    }

    /**
     * Cursor Mode:
     *  - Fist: move the cursor (hand position)
     *  - One finger: click at the cursor
     *  - Two fingers: go back
     */
    private fun onCursorFrame(lm: List<com.google.mediapipe.tasks.components.containers.NormalizedLandmark>) {
        if (lm.size < 21) return
        val metrics = resources.displayMetrics
        val wrist = lm[0]
        fun extended(tip: Int, pip: Int): Boolean {
            val t = hypot((lm[tip].x() - wrist.x()).toDouble(), (lm[tip].y() - wrist.y()).toDouble())
            val p = hypot((lm[pip].x() - wrist.x()).toDouble(), (lm[pip].y() - wrist.y()).toDouble())
            return t > p * 1.12
        }
        val index = extended(8, 6)
        val middle = extended(12, 10)
        val ring = extended(16, 14)
        val pinky = extended(20, 18)
        val count = listOf(index, middle, ring, pinky).count { it }

        val pose = when {
            count == 0 -> 1 // fist: move
            index && !middle && !ring && !pinky -> 2 // one finger: click
            index && middle && !ring && !pinky -> 3 // two fingers: back
            else -> 0
        }
        val now = SystemClock.uptimeMillis()
        if (pose != cursorPose) {
            cursorPose = pose
            cursorPoseSince = now
            cursorPoseFired = false
        }

        if (cursorX < 0f) {
            cursorX = metrics.widthPixels / 2f
            cursorY = metrics.heightPixels / 2f
        }

        // Hold a still fist for 5 seconds to activate / deactivate the cursor.
        if (pose == 1) {
            val c = lm[9]
            val moved = if (lastFistX < 0f) 0f else hypot(
                (c.x() - lastFistX).toDouble(), (c.y() - lastFistY).toDouble()
            ).toFloat()
            lastFistX = c.x()
            lastFistY = c.y()
            if (moved > 0.012f || fistStillSince == 0L) {
                if (moved > 0.012f) fistStillSince = now
                if (fistStillSince == 0L) fistStillSince = now
            }
            if (now - fistStillSince >= 5000L) {
                fistStillSince = now
                cursorActive = !cursorActive
                announce(if (cursorActive) "🖱️ Cursor Active" else "🖱️ Cursor Inactive")
                if (!cursorActive) removeCursor()
            }
        } else {
            fistStillSince = 0L
            lastFistX = -1f
            lastFistY = -1f
        }

        if (!cursorActive) {
            statusText = "Cursor Inactive — Hold a fist for 5 seconds to activate"
            return
        }

        // Pinch (thumb + index together) = drag; release pinch = drop.
        val pinchDist = kotlin.math.hypot(
            (lm[4].x() - lm[8].x()).toDouble(), (lm[4].y() - lm[8].y()).toDouble()).toFloat()
        if (!dragging && pinchDist < 0.045f) {
            dragging = true
            GestureAccessibilityService.instance?.dragStart(cursorX, cursorY)
            announce("🤏 Drag")
        } else if (dragging && pinchDist > 0.085f) {
            dragging = false
            GestureAccessibilityService.instance?.dragEnd(cursorX, cursorY)
            announce("🤏 Drop")
        }
        if (dragging || pose == 1) {
            // Move with the hand centre; mirror X for the front camera.
            val centre = lm[9]
            // High sensitivity: a small hand movement covers the whole screen.
            val nx = ((1f - centre.x()) - 0.31f) / 0.38f
            val ny = (centre.y() - 0.29f) / 0.42f
            val targetX = nx.coerceIn(0f, 1f) * metrics.widthPixels
            val targetY = ny.coerceIn(0f, 1f) * metrics.heightPixels
            // Adaptive smoothing: fast when far, steady when close.
            val dist = kotlin.math.hypot(targetX - cursorX, targetY - cursorY)
            val alpha = if (dist > 220f) 0.95f else if (dist > 70f) 0.80f else 0.58f
            cursorX += (targetX - cursorX) * alpha
            cursorY += (targetY - cursorY) * alpha
            if (dragging) GestureAccessibilityService.instance?.dragMove(cursorX, cursorY)
        }

        statusText = "Cursor Active — Fist moves, pinch drags, 1 finger clicks, 2 fingers back"
        main.post { showCursor(cursorX, cursorY) }

        if (!cursorPoseFired && now - cursorPoseSince >= 100L) {
            when (pose) {
                2 -> {
                    cursorPoseFired = true
                    GestureAccessibilityService.instance?.tapAt(cursorX, cursorY)
                    announce("☝️ Click")
                }
                3 -> {
                    cursorPoseFired = true
                    GestureAccessibilityService.instance?.goBack()
                    announce("✌️ Back")
                }
            }
        }
    }

    // ---- Keyboard Mode: table typing, fingertip (nail) tracking ----
    private var keyboardView: View? = null
    private var typedText = ""
    private var highlightKey = ""
    private var lastTipY = -1f
    private var lastTipZ = 0f
    private var lastKeyAt = 0L
    private val keyRows = listOf("QWERTYUIOP", "ASDFGHJKL", "ZXCVBNM")

    private fun keyAt(nx: Float, ny: Float): String {
        // Keyboard occupies lower half; map fingertip into rows.
        val row = ((ny - 0.45f) / 0.16f).toInt()
        if (row !in keyRows.indices) return if (ny > 0.93f) "SPACE" else ""
        val keys = keyRows[row]
        val col = (nx * keys.length).toInt().coerceIn(0, keys.length - 1)
        return keys[col].toString()
    }

    private fun onKeyboardFrame(hands: List<List<com.google.mediapipe.tasks.components.containers.NormalizedLandmark>>) {
        val now = SystemClock.uptimeMillis()
        // Most accurate fingertip: index tip (nail), smoothed.
        val lm = hands[0]
        val tip = lm[8]
        val nx = 1f - tip.x()
        val ny = tip.y()
        val key = keyAt(nx, ny)
        highlightKey = key
        // Tap = fingertip quickly dips down (table tap) then stops; also pinch types.
        val vy = if (lastTipY >= 0f) ny - lastTipY else 0f
        val vz = tip.z() - lastTipZ
        val pinch = kotlin.math.hypot((lm[4].x()-lm[8].x()).toDouble(), (lm[4].y()-lm[8].y()).toDouble()) < 0.04
        if (key.isNotEmpty() && now - lastKeyAt > 280L && (vy > 0.028f || pinch)) {
            lastKeyAt = now
            typedText += if (key == "SPACE") " " else key.lowercase()
            announce("⌨️ " + if (key == "SPACE") "Space" else key)
            GestureAccessibilityService.instance?.typeText(typedText)
        }
        lastTipY = ny; lastTipZ = tip.z()
        statusText = "Keyboard Mode — Tap fingertip on table to type"
        main.post { showKeyboard() }
    }

    private fun showKeyboard() {
        if (!Settings.canDrawOverlays(this)) return
        val wm = getSystemService(WindowManager::class.java) ?: return
        windowManager = wm
        if (keyboardView == null) {
            val view = object : View(this) {
                private val bg = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xD90B1226.toInt() }
                private val keyPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0x33FFFFFF }
                private val hotPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xFF38BDF8.toInt() }
                private val textPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.WHITE
                    textAlign = android.graphics.Paint.Align.CENTER
                    typeface = android.graphics.Typeface.DEFAULT_BOLD }
                override fun onDraw(canvas: android.graphics.Canvas) {
                    canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), dp(24).toFloat(), dp(24).toFloat(), bg)
                    textPaint.textSize = dp(15).toFloat()
                    canvas.drawText(typedText.takeLast(34).ifEmpty { "Type on the table..." },
                        width / 2f, dp(28).toFloat(), textPaint)
                    val top = dp(44).toFloat()
                    val rowH = (height - top - dp(52)) / 3f
                    keyRows.forEachIndexed { r, keys ->
                        val kw = width.toFloat() / keys.length
                        keys.forEachIndexed { i, ch ->
                            val left = i * kw + dp(3); val right = (i + 1) * kw - dp(3)
                            val t = top + r * rowH + dp(3); val b = top + (r + 1) * rowH - dp(3)
                            canvas.drawRoundRect(left, t, right, b, dp(10).toFloat(), dp(10).toFloat(),
                                if (highlightKey == ch.toString()) hotPaint else keyPaint)
                            textPaint.textSize = dp(17).toFloat()
                            canvas.drawText(ch.toString(), (left + right) / 2f, (t + b) / 2f + dp(6), textPaint)
                        }
                    }
                    val st = height - dp(46).toFloat()
                    canvas.drawRoundRect(width * 0.25f, st, width * 0.75f, height - dp(8).toFloat(),
                        dp(12).toFloat(), dp(12).toFloat(),
                        if (highlightKey == "SPACE") hotPaint else keyPaint)
                    textPaint.textSize = dp(14).toFloat()
                    canvas.drawText("SPACE", width / 2f, height - dp(22).toFloat(), textPaint)
                }
            }
            val metrics = resources.displayMetrics
            val params = WindowManager.LayoutParams(
                metrics.widthPixels - dp(20), (metrics.heightPixels * 0.42f).toInt(),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT
            ).apply { gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; y = dp(90) }
            keyboardView = view
            try { wm.addView(view, params) } catch (_: Exception) { keyboardView = null; return }
        }
        keyboardView?.invalidate()
    }

    private fun hideKeyboard() {
        val view = keyboardView ?: return
        main.post {
            try { windowManager?.removeView(view) } catch (_: Exception) {}
            if (keyboardView === view) keyboardView = null
        }
    }

    private fun showCursor(x: Float, y: Float) {
        if (!Settings.canDrawOverlays(this)) return
        val wm = getSystemService(WindowManager::class.java) ?: return
        windowManager = wm
        if (cursor == null) {
            val view = object : View(this) {
                private val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.WHITE
                    style = android.graphics.Paint.Style.FILL
                }
                private val stroke = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.BLACK
                    style = android.graphics.Paint.Style.STROKE
                    strokeWidth = dp(2).toFloat()
                    strokeJoin = android.graphics.Paint.Join.ROUND
                }
                override fun onDraw(canvas: android.graphics.Canvas) {
                    // Classic mouse pointer arrow; tip at top-left = click point.
                    val path = android.graphics.Path().apply {
                        moveTo(dp(4).toFloat(), dp(2).toFloat())
                        lineTo(dp(4).toFloat(), dp(30).toFloat())
                        lineTo(dp(12).toFloat(), dp(23).toFloat())
                        lineTo(dp(17).toFloat(), dp(34).toFloat())
                        lineTo(dp(22).toFloat(), dp(32).toFloat())
                        lineTo(dp(17).toFloat(), dp(21).toFloat())
                        lineTo(dp(27).toFloat(), dp(21).toFloat())
                        close()
                    }
                    canvas.drawPath(path, fill)
                    canvas.drawPath(path, stroke)
                }
            }.apply { elevation = dp(10).toFloat() }
            val params = WindowManager.LayoutParams(
                dp(32), dp(38),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT
            ).apply { gravity = Gravity.TOP or Gravity.START }
            cursor = view
            cursorParams = params
            try { wm.addView(view, params) } catch (_: Exception) { cursor = null; return }
        }
        cursorParams?.let { params ->
            params.x = (x - dp(4)).toInt()
            params.y = (y - dp(2)).toInt()
            try { wm.updateViewLayout(cursor, params) } catch (_: Exception) {}
        }
    }

    private fun removeCursor() {
        val view = cursor ?: return
        main.post {
            try { windowManager?.removeView(view) } catch (_: Exception) {}
            if (cursor === view) cursor = null
        }
        cursorX = -1f
        cursorY = -1f
    }

    private fun announce(label: String) {
        gestureCount++
        lastGestureLabel = label
        lastGestureAt = SystemClock.elapsedRealtime()
        main.post {
            pillOverride = label.substringBefore(' ')
            updatePill()
            main.removeCallbacks(clearOverride)
            main.postDelayed(clearOverride, 900L)
        }
    }

    private val clearOverride = Runnable {
        pillOverride = null
        updatePill()
    }

    // ----------------------------------------------------------------

    private fun startForegroundWithNotification() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(CHANNEL_ID, "Gesture Control", NotificationManager.IMPORTANCE_LOW)
        channel.description = "Hand gesture detection is running"
        manager?.createNotificationChannel(channel)

        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = Intent(this, CameraService::class.java).setAction(ACTION_STOP)
        val stop = PendingIntent.getService(this, 1, stopIntent, PendingIntent.FLAG_IMMUTABLE)

        val notification: Notification = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("Gesture Control is active")
            .setContentText("One finger = Scroll Up · Two fingers = Scroll Down")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentIntent(open)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stop)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    // ----------------------------------------------------------------

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun showPill() {
        if (pill != null || !Settings.canDrawOverlays(this)) return
        val wm = getSystemService(WindowManager::class.java) ?: return
        windowManager = wm

        val view = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(0xFFFFFFFF.toInt())
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(10), dp(16), dp(10))
            elevation = dp(8).toFloat()
        }
        pill = view

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(16)
            y = dp(120)
        }
        pillParams = params

        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        var longPressed = false
        val longPress = Runnable {
            if (!moved) {
                longPressed = true
                stopSelf()
            }
        }
        view.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY
                    startX = params.x; startY = params.y
                    moved = false; longPressed = false
                    main.postDelayed(longPress, 700L)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (abs(dx) > dp(8) || abs(dy) > dp(8)) {
                        moved = true
                        main.removeCallbacks(longPress)
                    }
                    if (moved) {
                        params.x = (startX + dx).toInt()
                        params.y = (startY + dy).toInt()
                        try { wm.updateViewLayout(v, params) } catch (_: Exception) {}
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    main.removeCallbacks(longPress)
                    if (!moved && !longPressed) togglePause()
                    true
                }
                else -> false
            }
        }

        try {
            wm.addView(view, params)
            updatePill()
        } catch (_: Exception) {
            pill = null
        }
    }

    private fun togglePause() {
        paused = !paused
        if (paused) detector.onNoHand()
        statusText = if (paused) "Paused" else "Active — Show your hand"
        updatePill()
    }

    private fun updatePill() {
        val view = pill ?: return
        view.text = pillOverride ?: if (paused) "▶ START" else "■ STOP"
        view.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(999).toFloat()
            setColor(if (paused) 0xB310B981.toInt() else 0xB3F43F5E.toInt())
            setStroke(dp(1), 0xB3FFFFFF.toInt())
        }
    }

    private fun removePill() {
        val view = pill ?: return
        try { windowManager?.removeView(view) } catch (_: Exception) {}
        pill = null
    }
}
