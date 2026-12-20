package com.maxos.app.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.maxos.app.R
import com.maxos.app.access.Pt
import com.maxos.app.core.AgentState
import com.maxos.app.core.AgentStateHolder
import com.maxos.app.core.PendingConfirmation
import com.maxos.app.service.MaxOsForegroundService
import com.maxos.app.voice.VoiceStore
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Floating orb plus the Approve/Cancel card, drawn over other apps. */
class OrbOverlay(private val context: Context) {
    private val wm = context.getSystemService(WindowManager::class.java)
    private val density = context.resources.displayMetrics.density
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val orb = OrbView(context)
    private val voices = VoiceStore(context)
    private var card: View? = null
    private var cardId: String? = null
    private var shown = false
    private var homeX: Int? = null

    private val params = LayoutParams(
        dp(56),
        dp(56),
        LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        x = context.resources.displayMetrics.widthPixels - dp(64)
        y = context.resources.displayMetrics.heightPixels / 3
    }

    fun show() {
        if (shown) return
        shown = true
        orb.setOnTouchListener(DragOrTap())
        wm.addView(orb, params)
        scope.launch { voices.current.collect { orb.name(it.displayName) } }
        scope.launch {
            AgentStateHolder.state.collect {
                orb.render(it)
                renderCard(it.confirmation)
            }
        }
    }

    fun hide() {
        if (!shown) return
        shown = false
        scope.cancel()
        renderCard(null)
        wm.removeView(orb)
    }

    /** Lets touches through while Max gestures, and leaves the spot if a stroke crosses it. */
    suspend fun stepAside(points: List<Pt>) = withContext(Dispatchers.Main.immediate) {
        if (!shown) return@withContext
        val size = dp(56)
        val inTheWay = points.any { it.x >= params.x - dp(16) && it.x <= params.x + size + dp(16) && it.y >= params.y - dp(16) && it.y <= params.y + size + dp(16) } || crosses(points, size)
        homeX = params.x
        params.flags = params.flags or LayoutParams.FLAG_NOT_TOUCHABLE
        val width = context.resources.displayMetrics.widthPixels
        if (inTheWay) params.x = if (params.x > width / 2) 0 else width - size
        wm.updateViewLayout(orb, params)
        if (inTheWay) delay(50) // until the window has moved
    }

    private fun crosses(points: List<Pt>, size: Int) = points.zipWithNext().any { (a, b) ->
        (0..10).any { i ->
            val x = a.x + (b.x - a.x) * i / 10
            val y = a.y + (b.y - a.y) * i / 10
            x >= params.x && x <= params.x + size && y >= params.y && y <= params.y + size
        }
    }

    suspend fun comeBack() = withContext(NonCancellable + Dispatchers.Main.immediate) {
        if (!shown) return@withContext
        params.flags = params.flags and LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        homeX?.let { params.x = it }
        homeX = null
        wm.updateViewLayout(orb, params)
    }

    fun flash() {
        orb.post { orb.flash() }
    }

    private fun onTap() {
        if (AgentStateHolder.state.value.active) MaxOsForegroundService.stop(context) else MaxOsForegroundService.start(context)
    }

    @SuppressLint("SetTextI18n")
    private fun renderCard(c: PendingConfirmation?) {
        if (c?.id == cardId) return
        card?.let(wm::removeView)
        card = null
        cardId = c?.id
        if (c == null) return
        val view = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(12))
            background = GradientDrawable().apply {
                setColor(CARD)
                setStroke(dp(1), EMBER)
                cornerRadius = dp(18).toFloat()
            }
            elevation = dp(8).toFloat()
            addView(
                TextView(context).apply {
                    text = "${voices.currentNow().displayName} needs your OK"
                    textSize = 12f
                    setTextColor(EMBER)
                    typeface = context.resources.getFont(R.font.inter)
                    setPadding(0, 0, 0, dp(8))
                }
            )
            addView(
                TextView(context).apply {
                    typeface = context.resources.getFont(R.font.inter)
                    text = c.question
                    textSize = 17f
                    setTextColor(TEXT)
                }
            )
            addView(
                LinearLayout(context).apply {
                    gravity = Gravity.END
                    addView(
                        Button(context).apply {
                            text = "Cancel"
                            style(filled = false)
                            setOnClickListener { MaxOsForegroundService.answer(context, c.id, false) }
                        }
                    )
                    addView(
                        Button(context).apply {
                            text = "Approve"
                            style(filled = true)
                            setOnClickListener {
                                isEnabled = false
                                MaxOsForegroundService.answer(context, c.id, true)
                            }
                        }
                    )
                }
            )
        }
        val lp = LayoutParams(
            minOf(context.resources.displayMetrics.widthPixels - dp(32), dp(480)),
            LayoutParams.WRAP_CONTENT,
            LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(48)
        }
        wm.addView(view, lp)
        card = view
    }

    private fun Button.style(filled: Boolean) {
        isAllCaps = false
        typeface = context.resources.getFont(R.font.inter)
        stateListAnimator = null
        setTextColor(if (filled) INK else TEXT)
        background = GradientDrawable().apply {
            setColor(if (filled) EMBER else Color.TRANSPARENT)
            cornerRadius = dp(24).toFloat()
        }
    }

    private fun dp(v: Int) = (v * density).toInt()

    private inner class DragOrTap : View.OnTouchListener {
        private var downX = 0f
        private var downY = 0f
        private var startX = 0
        private var startY = 0
        private var dragging = false
        private val slop = ViewConfiguration.get(context).scaledTouchSlop

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, e: MotionEvent): Boolean {
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX
                    downY = e.rawY
                    startX = params.x
                    startY = params.y
                    dragging = false
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (abs(dx) > slop || abs(dy) > slop) dragging = true
                    if (dragging) {
                        params.x = startX + dx.toInt()
                        params.y = startY + dy.toInt()
                        wm.updateViewLayout(orb, params)
                    }
                }

                MotionEvent.ACTION_UP -> if (!dragging) onTap()
            }
            return true
        }
    }
}

/** The Ember Orb on its dark tile, with a halo that follows the voice. */
@SuppressLint("ViewConstructor")
private class OrbView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val mark = checkNotNull(context.getDrawable(R.drawable.ic_launcher_foreground))
    private var state = AgentState()
    private var flashing = false
    private var name = "Max"

    fun name(n: String) {
        name = n
        describe()
    }

    private fun describe() {
        contentDescription = if (state.active) "Stop talking to $name" else "Talk to $name"
    }

    fun render(s: AgentState) {
        if (s.phase == state.phase && s.screenShare == state.screenShare && abs(s.level - state.level) < 0.02f) return
        state = s
        describe()
        invalidate()
    }

    fun flash() {
        flashing = true
        invalidate()
        postDelayed({
            flashing = false
            invalidate()
        }, 350)
    }

    override fun onDraw(canvas: Canvas) {
        val r = width / 2f
        paint.color = if (flashing) Color.WHITE else EMBER
        paint.alpha = if (state.active || flashing) 150 else 0
        canvas.drawCircle(r, r, r * (0.86f + 0.14f * state.level), paint)
        paint.color = INK
        val tile = r * 0.8f
        canvas.drawCircle(r, r, tile, paint)
        // The icon's middle 72 of 108 units fill the tile.
        val half = (tile * 1.5f).toInt()
        mark.setBounds(r.toInt() - half, r.toInt() - half, r.toInt() + half, r.toInt() + half)
        mark.draw(canvas)
        if (state.screenShare) {
            // A red dot while Max can see the screen, opposite the mark's own spark.
            paint.color = 0xFFEF4444.toInt()
            canvas.drawCircle(r * 0.35f, r * 1.65f, r * 0.28f, paint)
        }
    }
}

private const val INK = 0xFF0B0C0E.toInt()
private const val CARD = 0xFF1C1F24.toInt()
private const val TEXT = 0xFFF3EFE9.toInt()
private const val EMBER = 0xFFFF8A3D.toInt()
