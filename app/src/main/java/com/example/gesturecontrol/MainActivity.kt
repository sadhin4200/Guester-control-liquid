package com.example.gesturecontrol

import android.Manifest
import android.animation.ObjectAnimator
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat

class MainActivity : Activity() {

    private companion object {
        const val BG = 0xFF0B1026.toInt()
        const val CARD = 0x2EFFFFFF.toInt() // frosted glass
        const val CARD_STROKE = 0x66FFFFFF.toInt() // glass edge highlight
        const val TEXT = 0xFFFFFFFF.toInt()
        const val MUTED = 0xFFC7D2FE.toInt()
        const val ACCENT = 0xFF7DD3FC.toInt()
        const val GREEN = 0xFF6EE7B7.toInt()
        const val RED = 0xFFFDA4AF.toInt()
        const val REQ_PERMS = 10
    }

    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, 500L)
        }
    }

    private lateinit var statusDot: View
    private lateinit var statusLabel: TextView
    private lateinit var lastLabel: TextView
    private lateinit var startButton: Button
    private lateinit var setupProgress: TextView
    private lateinit var statGestures: TextView
    private lateinit var statSession: TextView
    private lateinit var statMode: TextView
    private lateinit var modeButton: Button
    private lateinit var sensitivityButton: Button
    private val actionLabels = mutableMapOf<HandGesture, TextView>()
    private var pulse: ObjectAnimator? = null

    private class SetupRow(val badge: TextView, val action: Button)
    private lateinit var camRow: SetupRow
    private lateinit var accRow: SetupRow
    private lateinit var overlayRow: SetupRow

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = BG
        window.navigationBarColor = BG
        setContentView(buildUi())
    }

    override fun onResume() {
        super.onResume()
        handler.post(ticker)
    }

    override fun onPause() {
        handler.removeCallbacks(ticker)
        super.onPause()
    }

    // ------------------------------------------------------------ UI

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radiusDp: Int, stroke: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(color)
            if (stroke != null) setStroke(dp(1), stroke)
        }

    private fun gradient(radiusDp: Int): GradientDrawable =
        GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xFF243B8F.toInt(), 0xFF6C8CFF.toInt(), 0xFF2DD4A0.toInt())
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
        }

    /** iOS-style Liquid Glass: translucent frost, bright rim, soft specular sheen. */
    private fun glass(radiusDp: Int): GradientDrawable =
        GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0x4DFFFFFF.toInt(), 0x1AFFFFFF.toInt(), 0x0DFFFFFF.toInt())
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setStroke(dp(1), 0x73FFFFFF.toInt())
        }

    private fun aurora(): GradientDrawable =
        GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(
                0xFF0B1026.toInt(), 0xFF312E81.toInt(), 0xFF7C3AED.toInt(),
                0xFF0EA5E9.toInt(), 0xFF134E4A.toInt()
            )
        ).apply { shape = GradientDrawable.RECTANGLE }

    private fun label(text: String, sp: Float, color: Int, bold: Boolean = false): TextView =
        TextView(this).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }

    private fun lp(top: Int = 0): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(top) }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = glass(28)
        elevation = dp(10).toFloat()
        setPadding(dp(20), dp(18), dp(20), dp(18))
    }

    private fun pillButton(text: String, fill: Int, textColor: Int, heightDp: Int): Button =
        Button(this).apply {
            this.text = text
            isAllCaps = false
            stateListAnimator = null
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
            background = rounded(fill, 999, 0x66FFFFFF.toInt())
            minHeight = dp(heightDp)
            minimumHeight = dp(heightDp)
        }

    private fun buildUi(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(44), dp(20), dp(32))
        }

        // Professional dashboard header
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = glass(32)
            setPadding(dp(20), dp(20), dp(20), dp(20))
            elevation = dp(12).toFloat()
        }
        hero.addView(label("✋  GESTURE CONTROL  ·  LIQUID", 12f, 0xFFE0F2FE.toInt(), true))
        hero.addView(label("Control by Hand Gesture", 28f, Color.WHITE, true), lp(8))
        hero.addView(
            label("Control your phone hands-free. Show a hand gesture to the camera to scroll, like, pause and more.", 14f, 0xFFE8EEFF.toInt()),
            lp(6)
        )
        root.addView(hero)

        //
        val status = card()
        val statusRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        statusDot = View(this).apply { background = rounded(MUTED, 6) }
        statusRow.addView(statusDot, LinearLayout.LayoutParams(dp(12), dp(12)))
        statusLabel = label("Stopped", 18f, TEXT, true)
        statusRow.addView(statusLabel, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            .apply { leftMargin = dp(12) })
        status.addView(statusRow)
        lastLabel = label("Last gesture: —", 13f, MUTED)
        status.addView(lastLabel, lp(8))
        startButton = pillButton("▶  START", 0xCC38BDF8.toInt(), Color.WHITE, 56)
        startButton.setOnClickListener { toggleService() }
        status.addView(startButton, lp(16))
        root.addView(status, lp(16))

        // Dashboard stats
        val stats = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        statGestures = addStat(stats, "0", "Total Gestures")
        statSession = addStat(stats, "00:00", "Session Time")
        statMode = addStat(stats, "OFF", "Mode")
        root.addView(stats, lp(14))

        //
        val setup = card()
        val setupHead = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        setupHead.addView(label("Setup Checklist", 16f, TEXT, true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        setupProgress = label("0/3 complete", 12.5f, ACCENT, true)
        setupHead.addView(setupProgress)
        setup.addView(setupHead)
        camRow = addSetupRow(setup, "1. Camera Permission", "Allow") { requestPerms() }
        accRow = addSetupRow(setup, "2. Accessibility Service", "Enable") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            toast("Select Gesture Control from the list and turn it on")
        }
        overlayRow = addSetupRow(setup, "3. Floating Button (Optional)", "Allow") {
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
        }
        root.addView(setup, lp(14))

        //
        val gestures = card()
        gestures.addView(label("Gesture Customization", 16f, TEXT, true))
        gestures.addView(label("Tap any gesture to change its action. Your settings are saved automatically.", 12.5f, MUTED), lp(4))
        gestures.addView(customizeRow("☝️", "One Finger", HandGesture.SCROLL_UP), lp(12))
        gestures.addView(customizeRow("✌️", "Two Fingers", HandGesture.SCROLL_DOWN), lp(12))
        gestures.addView(customizeRow("👍", "Thumbs Up", HandGesture.THUMBS_UP), lp(12))
        gestures.addView(customizeRow("✊", "Fist", HandGesture.FIST), lp(12))
        gestures.addView(customizeRow("✋", "Open Palm Hold", HandGesture.PALM_HOLD), lp(12))
        gestures.addView(customizeRow("🤟", "Three Fingers Hold", HandGesture.THREE_FINGERS), lp(12))

        modeButton = pillButton("", 0x33FFFFFF.toInt(), TEXT, 46)
        modeButton.setOnClickListener {
            val next = GestureSettings.cycleControlMode(this)
            refreshCustomize()
            toast(
                if (next == ControlMode.CURSOR) {
                    "Cursor Mode: fist moves, 1 finger clicks, 2 fingers back"
                } else {
                    "Gesture Mode"
                }
            )
        }
        gestures.addView(modeButton, lp(16))

        sensitivityButton = pillButton("", 0x33FFFFFF.toInt(), TEXT, 46)
        sensitivityButton.setOnClickListener {
            val next = GestureSettings.cycleSensitivity(this)
            refreshCustomize()
            toast("Sensitivity: ${next.label}")
        }
        gestures.addView(sensitivityButton, lp(16))

        val resetButton = pillButton("↺  Reset to Defaults", 0x1AFFFFFF.toInt(), MUTED, 42)
        resetButton.setOnClickListener {
            GestureSettings.reset(this)
            refreshCustomize()
            toast("Default settings restored")
        }
        gestures.addView(resetButton, lp(10))
        root.addView(gestures, lp(14))

        // About the developer
        val about = card()
        about.addView(label("About the Developer", 16f, TEXT, true))
        val aboutRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val photo = ImageView(this).apply {
            setImageResource(R.drawable.about)
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = glass(24)
            clipToOutline = true
            elevation = dp(6).toFloat()
            contentDescription = "MD SADIQUL ISLAM"
        }
        aboutRow.addView(photo, LinearLayout.LayoutParams(dp(92), dp(92)))
        val aboutTexts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        aboutTexts.addView(label("MD SADIQUL ISLAM", 19f, TEXT, true))
        aboutTexts.addView(label("App Developer & Builder", 13f, ACCENT, true), lp(3))
        aboutTexts.addView(
            label("Degree Student (2nd Year)\nGaibandha Govt. College", 12.5f, MUTED), lp(6)
        )
        aboutRow.addView(
            aboutTexts,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { leftMargin = dp(16) }
        )
        about.addView(aboutRow, lp(14))
        about.addView(
            label(
                "I build practical Android applications that solve everyday problems " +
                    "with clean design, fast performance and a polished user experience. " +
                    "Gesture Control reflects my focus on accessible, hands-free interaction " +
                    "powered by on-device machine learning.",
                13.5f, MUTED
            ), lp(14)
        )
        about.addView(label("Email · mdsadikul0islam@gmail.com", 12.5f, ACCENT, true), lp(10))
        about.addView(label("GitHub · github.com/sadhin4200", 12.5f, ACCENT, true), lp(4))
        root.addView(about, lp(14))

        root.addView(
            label(
                "Tip: Hold your hand in view of the front camera and keep each gesture steady for a moment. " +
                    "Detection works best in good lighting. Tap the floating button to pause; long-press to stop.",
                12.5f, MUTED
            ), lp(16)
        )

        refreshCustomize()
        return ScrollView(this).apply {
            background = aurora()
            isFillViewport = true
            addView(root)
        }
    }

    private fun addStat(parent: LinearLayout, value: String, caption: String): TextView {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = glass(24)
            setPadding(dp(8), dp(14), dp(8), dp(14))
        }
        val valueView = label(value, 20f, TEXT, true).apply { gravity = Gravity.CENTER }
        box.addView(valueView)
        box.addView(label(caption, 11.5f, MUTED).apply { gravity = Gravity.CENTER }, lp(4))
        val params = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        if (parent.childCount > 0) params.leftMargin = dp(10)
        parent.addView(box, params)
        return valueView
    }

    private fun customizeRow(icon: String, title: String, gesture: HandGesture): View {
        val row = gestureRow(icon, title, "")
        val subtitle = (row as LinearLayout).getChildAt(1) as LinearLayout
        val actionView = subtitle.getChildAt(1) as TextView
        actionLabels[gesture] = actionView
        row.isClickable = true
        row.setOnClickListener {
            val next = GestureSettings.cycleAction(this, gesture)
            refreshCustomize()
            toast("$title → ${next.label}")
        }
        return row
    }

    private fun refreshCustomize() {
        for ((gesture, view) in actionLabels) {
            view.text = "${GestureSettings.actionFor(this, gesture).label}  ›"
        }
        if (::modeButton.isInitialized) {
            modeButton.text = "🖱️ Control Mode: ${GestureSettings.controlMode(this).label}  ›"
        }
        if (::sensitivityButton.isInitialized) {
            sensitivityButton.text = "⚡ Sensitivity: ${GestureSettings.sensitivity(this).label}  ›"
        }
    }

    private fun addSetupRow(parent: LinearLayout, title: String, actionText: String, onClick: () -> Unit): SetupRow {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val badge = label("✗", 18f, RED, true)
        row.addView(badge, LinearLayout.LayoutParams(dp(26), ViewGroup.LayoutParams.WRAP_CONTENT))
        row.addView(
            label(title, 14f, TEXT),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        val action = pillButton(actionText, 0x33FFFFFF.toInt(), TEXT, 38).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setPadding(dp(14), 0, dp(14), 0)
            setOnClickListener { onClick() }
        }
        row.addView(action, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)))
        parent.addView(row, lp(12))
        return SetupRow(badge, action)
    }

    private fun gestureRow(icon: String, title: String, subtitle: String): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val iconView = TextView(this).apply {
            text = icon
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x33FFFFFF.toInt())
            }
        }
        row.addView(iconView, LinearLayout.LayoutParams(dp(48), dp(48)))
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(label(title, 15f, TEXT, true))
        texts.addView(label(subtitle, 13f, MUTED), lp(2))
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            .apply { leftMargin = dp(14) })
        return row
    }

    // ----------------------------------------------------------------

    private fun hasCamera() =
        checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun refresh() {
        val running = CameraService.isRunning
        statusLabel.text = if (running) CameraService.statusText else "Stopped"
        statusDot.background = rounded(if (running) GREEN else MUTED, 6)
        setPulse(running)

        val at = CameraService.lastGestureAt
        lastLabel.text = if (at == 0L) "Last gesture: —" else {
            val secs = (SystemClock.elapsedRealtime() - at) / 1000
            "Last gesture: ${CameraService.lastGestureLabel}  ·  $secs seconds ago"
        }

        startButton.text = if (running) "■  STOP" else "▶  START"
        startButton.background = rounded(if (running) 0xCCF43F5E.toInt() else 0xCC38BDF8.toInt(), 999, 0x80FFFFFF.toInt())

        val camOk = hasCamera()
        val accOk = GestureAccessibilityService.isRunning
        val overlayOk = Settings.canDrawOverlays(this)
        applyRow(camRow, camOk)
        applyRow(accRow, accOk)
        applyRow(overlayRow, overlayOk)
        val done = listOf(camOk, accOk, overlayOk).count { it }
        setupProgress.text = "$done/3 complete"
        setupProgress.setTextColor(if (done == 3) GREEN else ACCENT)

        statGestures.text = CameraService.gestureCount.toString()
        statMode.text = if (running) "LIVE" else "OFF"
        statMode.setTextColor(if (running) GREEN else MUTED)
        val started = CameraService.startedAt
        statSession.text = if (!running || started == 0L) "00:00" else {
            val totalSecs = ((SystemClock.elapsedRealtime() - started) / 1000).coerceAtLeast(0)
            "%02d:%02d".format(totalSecs / 60, totalSecs % 60)
        }
    }

    private fun applyRow(row: SetupRow, ok: Boolean) {
        row.badge.text = if (ok) "✓" else "✗"
        row.badge.setTextColor(if (ok) GREEN else RED)
        row.action.visibility = if (ok) View.GONE else View.VISIBLE
    }

    private fun setPulse(on: Boolean) {
        if (on && pulse == null) {
            pulse = ObjectAnimator.ofFloat(statusDot, View.ALPHA, 1f, 0.3f).apply {
                duration = 900L
                repeatMode = android.animation.ValueAnimator.REVERSE
                repeatCount = android.animation.ValueAnimator.INFINITE
                start()
            }
        } else if (!on && pulse != null) {
            pulse?.cancel()
            pulse = null
            statusDot.alpha = 1f
        }
    }

    // ----------------------------------------------------------------

    private fun toggleService() {
        if (CameraService.isRunning) {
            stopService(Intent(this, CameraService::class.java))
            return
        }
        if (!hasCamera()) {
            requestPerms()
            return
        }
        if (!GestureAccessibilityService.isRunning) {
            toast("Enable the Accessibility service for scroll and like actions")
        }
        ContextCompat.startForegroundService(this, Intent(this, CameraService::class.java))
    }

    private fun requestPerms() {
        val perms = mutableListOf(Manifest.permission.CAMERA)
        if (Build.VERSION.SDK_INT >= 33) perms.add(Manifest.permission.POST_NOTIFICATIONS)
        requestPermissions(perms.toTypedArray(), REQ_PERMS)
    }

    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_PERMS) {
            if (hasCamera()) toast("Camera permission granted — tap START")
            else toast("Camera permission is required")
        }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
