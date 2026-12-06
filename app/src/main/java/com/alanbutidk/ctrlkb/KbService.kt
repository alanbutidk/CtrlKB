package com.alanbutidk.ctrlkb

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject
import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.SecureRandom
import java.util.concurrent.Callable
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

class KbService : InputMethodService() {

    private enum class Mod { OFF, ONCE, LOCK }

    private class Key(val label: String, val shifted: String, val code: Int)

    private class Layout(val name: String, val rows: List<String>)

    private val layouts = listOf(
        Layout("QWERTY", listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")),
        Layout("QWERTZ", listOf("qwertzuiop", "asdfghjkl", "yxcvbnm")),
        Layout("AZERTY", listOf("azertyuiop", "qsdfghjklm", "wxcvbn")),
        Layout("Dvorak", listOf("',.pyfgcrl", "aoeuidhtns", ";qjkxbmwvz")),
        Layout("Colemak", listOf("qwfpgjluy;", "arstdhneio", "zxcvbkm"))
    )

    private val table: Map<Char, Key> = buildMap {
        for (c in 'a'..'z') put(c, Key(c.toString(), c.uppercase(), KeyEvent.KEYCODE_A + (c - 'a')))
        for (c in '0'..'9') {
            put(c, Key(c.toString(), ")!@#$%^&*("[c - '0'].toString(), KeyEvent.KEYCODE_0 + (c - '0')))
        }
        listOf(
            Triple('`', "~", KeyEvent.KEYCODE_GRAVE),
            Triple('-', "_", KeyEvent.KEYCODE_MINUS),
            Triple('=', "+", KeyEvent.KEYCODE_EQUALS),
            Triple('[', "{", KeyEvent.KEYCODE_LEFT_BRACKET),
            Triple(']', "}", KeyEvent.KEYCODE_RIGHT_BRACKET),
            Triple('\\', "|", KeyEvent.KEYCODE_BACKSLASH),
            Triple(';', ":", KeyEvent.KEYCODE_SEMICOLON),
            Triple('\'', "\"", KeyEvent.KEYCODE_APOSTROPHE),
            Triple(',', "<", KeyEvent.KEYCODE_COMMA),
            Triple('.', ">", KeyEvent.KEYCODE_PERIOD),
            Triple('/', "?", KeyEvent.KEYCODE_SLASH)
        ).forEach { (c, s, code) -> put(c, Key(c.toString(), s, code)) }
    }

    private var ctrl = Mod.OFF
    private var alt = Mod.OFF
    private var shift = Mod.OFF
    private var layoutIndex = 0
    private var panelOpen = false
    private var fnOpen = false
    private val modViews = HashMap<String, TextView>()
    private val keyViews = ArrayList<Pair<Key, TextView>>()
    private val handler = Handler(Looper.getMainLooper())
    private val remoteHandler = Handler(Looper.getMainLooper())

    private var server: RemoteServer? = null
    private var statusView: TextView? = null
    private var statusText = ""

    private val keyBg = 0xFF3A3A3A.toInt()
    private val onceBg = 0xFF1E88E5.toInt()
    private val lockBg = 0xFFFB8C00.toInt()

    override fun onCreate() {
        super.onCreate()
        layoutIndex = getSharedPreferences("kb", MODE_PRIVATE).getInt("layout", 0).coerceIn(0, layouts.size - 1)
    }

    override fun onEvaluateInputViewShown(): Boolean {
        super.onEvaluateInputViewShown()
        return true
    }

    override fun onDestroy() {
        server?.stop()
        server = null
        super.onDestroy()
    }

    override fun onCreateInputView(): View {
        modViews.clear()
        keyViews.clear()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF1B1B1B.toInt())
            setPadding(dp(2), dp(2), dp(2), dp(2))
        }

        val st = TextView(this).apply {
            setTextColor(0xFF90CAF9.toInt())
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(0, dp(2), 0, dp(2))
        }
        statusView = st

        val fnRow = row((1..12).map { special("F$it", KeyEvent.KEYCODE_F1 + it - 1) })
        fnRow.visibility = if (fnOpen) View.VISIBLE else View.GONE

        val fnToggle = cell("Fn")
        fnToggle.setOnClickListener {
            it.buzz()
            fnOpen = !fnOpen
            fnRow.visibility = if (fnOpen) View.VISIBLE else View.GONE
        }

        val rmt = cell("Rmt")
        rmt.background = bg(if (server != null) onceBg else keyBg)
        rmt.setOnClickListener {
            it.buzz()
            toggleRemote()
            rmt.background = bg(if (server != null) onceBg else keyBg)
        }

        val lay = cell(layouts[layoutIndex].name)
        lay.setOnClickListener {
            it.buzz()
            layoutIndex = (layoutIndex + 1) % layouts.size
            getSharedPreferences("kb", MODE_PRIVATE).edit().putInt("layout", layoutIndex).apply()
            setInputView(onCreateInputView())
        }

        val symRow = row("`-=[]\\;'/".map { keyCell(table.getValue(it)) })
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(symRow)
            addView(row(listOf(fnToggle, rmt, lay)))
            visibility = if (panelOpen) View.VISIBLE else View.GONE
        }
        val symToggle = cell("Sym", 1.1f)
        symToggle.setOnClickListener {
            it.buzz()
            panelOpen = !panelOpen
            panel.visibility = if (panelOpen) View.VISIBLE else View.GONE
        }

        root.addView(st)
        root.addView(fnRow)
        root.addView(panel)
        root.addView(row(listOf(
            special("Esc", KeyEvent.KEYCODE_ESCAPE),
            special("Tab", KeyEvent.KEYCODE_TAB),
            special("\u2190", KeyEvent.KEYCODE_DPAD_LEFT, true),
            special("\u2191", KeyEvent.KEYCODE_DPAD_UP, true),
            special("\u2193", KeyEvent.KEYCODE_DPAD_DOWN, true),
            special("\u2192", KeyEvent.KEYCODE_DPAD_RIGHT, true),
            special("Home", KeyEvent.KEYCODE_MOVE_HOME),
            special("End", KeyEvent.KEYCODE_MOVE_END),
            special("PgUp", KeyEvent.KEYCODE_PAGE_UP, true),
            special("PgDn", KeyEvent.KEYCODE_PAGE_DOWN, true),
            special("Del", KeyEvent.KEYCODE_FORWARD_DEL, true)
        )))
        root.addView(row("1234567890".map { keyCell(table.getValue(it)) }))
        letterRows(layouts[layoutIndex]).forEach { root.addView(it) }

        val space = cell("space", 3.2f)
        space.setOnClickListener {
            it.buzz()
            if (plain()) currentInputConnection?.commitText(" ", 1) else sendKey(KeyEvent.KEYCODE_SPACE)
            release()
        }
        root.addView(row(listOf(
            modCell("Ctrl", { ctrl }, { ctrl = it }, 1.3f),
            modCell("Alt", { alt }, { alt = it }, 1.3f),
            symToggle,
            keyCell(table.getValue(','), 0.9f),
            space,
            keyCell(table.getValue('.'), 0.9f),
            special("\u23ce", KeyEvent.KEYCODE_ENTER, false, 1.5f)
        )))

        showStatus()
        paint()
        return root
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        handler.removeCallbacksAndMessages(null)
    }

    private fun letterRows(l: Layout): List<LinearLayout> {
        val r1 = row(l.rows[0].map { keyCell(table.getValue(it)) })

        val n2 = l.rows[1].length
        val pad = (10 - n2) / 2f
        val r2 = ArrayList<View>()
        if (pad > 0f) r2 += spacer(pad)
        l.rows[1].forEach { r2 += keyCell(table.getValue(it)) }
        if (pad > 0f) r2 += spacer(pad)

        val n3 = l.rows[2].length
        val side = if (n3 <= 7) (10 - n3) / 2f else 1f
        val w = (10 - 2 * side) / n3
        val r3 = ArrayList<View>()
        r3 += modCell("Shift", { shift }, { shift = it }, side, "\u21e7")
        l.rows[2].forEach { r3 += keyCell(table.getValue(it), w) }
        r3 += special("\u232b", KeyEvent.KEYCODE_DEL, true, side)

        return listOf(r1, row(r2), row(r3))
    }

    private fun View.buzz() {
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun spacer(weight: Float) = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, weight)
    }

    private fun bg(color: Int): StateListDrawable {
        fun shape(fill: Int, stroke: Int, w: Int) = GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(4).toFloat()
            setStroke(w, stroke)
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), shape(0xFF607D8B.toInt(), Color.BLACK, dp(1)))
            addState(intArrayOf(android.R.attr.state_focused), shape(color, Color.WHITE, dp(2)))
            addState(intArrayOf(), shape(color, Color.BLACK, dp(1)))
        }
    }

    private fun cell(label: String, weight: Float = 1f): TextView = TextView(this).apply {
        text = label
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        textSize = 14f
        isFocusable = true
        isClickable = true
        background = bg(keyBg)
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, weight).apply {
            setMargins(dp(1), dp(1), dp(1), dp(1))
        }
    }

    private fun row(views: List<View>) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(42)
        )
        views.forEach { addView(it) }
    }

    private fun keyCell(k: Key, weight: Float = 1f): TextView {
        val v = cell(k.label, weight)
        keyViews += k to v
        v.setOnClickListener {
            it.buzz()
            typeKey(k)
        }
        return v
    }

    private fun special(label: String, code: Int, repeat: Boolean = false, weight: Float = 1f): TextView {
        val v = cell(label, weight)
        v.setOnClickListener {
            it.buzz()
            sendKey(code)
            release()
        }
        if (repeat) {
            v.setOnTouchListener { view, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        view.isPressed = true
                        view.buzz()
                        sendKey(code)
                        release()
                        startRepeat(code)
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        view.isPressed = false
                        handler.removeCallbacksAndMessages(null)
                    }
                }
                true
            }
        }
        return v
    }

    private fun modCell(
        name: String,
        get: () -> Mod,
        set: (Mod) -> Unit,
        weight: Float = 1f,
        label: String = name
    ): TextView {
        val v = cell(label, weight)
        modViews[name] = v
        v.setOnClickListener {
            it.buzz()
            set(if (get() == Mod.OFF) Mod.ONCE else Mod.OFF)
            paint()
        }
        v.setOnLongClickListener {
            it.buzz()
            set(Mod.LOCK)
            paint()
            true
        }
        return v
    }

    private fun startRepeat(code: Int) {
        val r = object : Runnable {
            override fun run() {
                sendKey(code)
                handler.postDelayed(this, 50)
            }
        }
        handler.postDelayed(r, 400)
    }

    private fun paint() {
        listOf("Ctrl" to ctrl, "Alt" to alt, "Shift" to shift).forEach { (n, m) ->
            modViews[n]?.background = bg(
                when (m) {
                    Mod.OFF -> keyBg
                    Mod.ONCE -> onceBg
                    Mod.LOCK -> lockBg
                }
            )
        }
        val shifted = shift != Mod.OFF
        keyViews.forEach { (k, v) -> v.text = if (shifted) k.shifted else k.label }
    }

    private fun release() {
        if (ctrl == Mod.ONCE) ctrl = Mod.OFF
        if (alt == Mod.ONCE) alt = Mod.OFF
        if (shift == Mod.ONCE) shift = Mod.OFF
        paint()
    }

    private fun plain() = ctrl == Mod.OFF && alt == Mod.OFF

    private fun typeKey(k: Key) {
        if (plain()) {
            currentInputConnection?.commitText(if (shift != Mod.OFF) k.shifted else k.label, 1)
        } else {
            sendKey(k.code)
        }
        release()
    }

    private fun typeText(t: String) {
        val ic = currentInputConnection ?: return
        t.replace("\r", "").split("\n").forEachIndexed { i, part ->
            if (i > 0) sendKey(KeyEvent.KEYCODE_ENTER, false, false, false)
            if (part.isNotEmpty()) ic.commitText(part, 1)
        }
    }

    private fun sendKey(
        code: Int,
        useCtrl: Boolean = ctrl != Mod.OFF,
        useAlt: Boolean = alt != Mod.OFF,
        useShift: Boolean = shift != Mod.OFF
    ) {
        val ic = currentInputConnection ?: return
        val held = ArrayList<Pair<Int, Int>>()
        if (useCtrl) held += KeyEvent.KEYCODE_CTRL_LEFT to (KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)
        if (useAlt) held += KeyEvent.KEYCODE_ALT_LEFT to (KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON)
        if (useShift) held += KeyEvent.KEYCODE_SHIFT_LEFT to (KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON)

        val t = SystemClock.uptimeMillis()
        var meta = 0
        for ((kc, f) in held) {
            meta = meta or f
            ic.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, kc, 0, meta))
        }
        ic.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0, meta))
        ic.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0, meta))
        for ((kc, f) in held.asReversed()) {
            ic.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, kc, 0, meta))
            meta = meta and f.inv()
        }
    }

    private fun remoteInput(o: JSONObject): Boolean {
        val task = FutureTask(Callable {
            if (currentInputConnection == null) {
                false
            } else {
                if (o.has("t")) {
                    typeText(o.getString("t"))
                } else {
                    sendKey(o.getInt("k"), o.optBoolean("c"), o.optBoolean("a"), o.optBoolean("s"))
                }
                true
            }
        })
        remoteHandler.post(task)
        return try {
            task.get(2, TimeUnit.SECONDS)
        } catch (e: Exception) {
            false
        }
    }

    private fun toggleRemote() {
        val running = server
        if (running != null) {
            running.stop()
            server = null
            statusText = ""
        } else {
            val pin = "%06d".format(SecureRandom().nextInt(1_000_000))
            val candidate = RemoteServer(8765, pin, ::remoteInput)
            try {
                candidate.start()
                server = candidate
                statusText = "http://" + localIp() + ":8765   PIN " + pin
            } catch (e: Exception) {
                statusText = "remote failed: " + e.message
            }
        }
        showStatus()
    }

    private fun showStatus() {
        statusView?.apply {
            text = statusText
            visibility = if (statusText.isEmpty()) View.GONE else View.VISIBLE
        }
    }

    private fun localIp(): String {
        try {
            for (ni in NetworkInterface.getNetworkInterfaces().toList()) {
                for (a in ni.inetAddresses.toList()) {
                    if (a is Inet4Address && !a.isLoopbackAddress && a.isSiteLocalAddress) {
                        return a.hostAddress ?: continue
                    }
                }
            }
        } catch (e: Exception) {
            return "?"
        }
        return "?"
    }
}
