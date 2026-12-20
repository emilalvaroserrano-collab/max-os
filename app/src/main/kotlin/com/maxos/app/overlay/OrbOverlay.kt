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
import com.maxos.app.core.AgentPhase
import com.maxos.app.core.AgentState
import com.maxos.app.core.AgentStateHolder
import com.maxos.app.core.PendingConfirmation
import com.maxos.app.service.MaxOsForegroundService
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Floating orb plus the Approve/Cancel card, drawn over other apps. */
class OrbOverlay(private val context: Context) {
    private val wm = context.getSystemService(WindowManager::class.java)
    private val density = context.resources.displayMetrics.density
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val orb = OrbView(context)
    private var card: View? = null
    private var cardId: String? = null
    private var shown = false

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
                setColor(Color.WHITE)
                cornerRadius = dp(20).toFloat()
            }
            elevation = dp(8).toFloat()
            addView(
                TextView(context).apply {
                    text = c.question
                    textSize = 17f
                    setTextColor(Color.BLACK)
                }
            )
            addView(
                LinearLayout(context).apply {
                    gravity = Gravity.END
                    addView(
                        Button(context).apply {
                            text = "Cancel"
                            setOnClickListener { MaxOsForegroundService.answer(context, c.id, false) }
                        }
                    )
                    addView(
                        Button(context).apply {
                            text = "Approve"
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
            LayoutParams.MATCH_PARENT,
            LayoutParams.WRAP_CONTENT,
            LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM
            y = dp(48)
            horizontalMargin = 0.04f
        }
        wm.addView(view, lp)
        card = view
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

@SuppressLint("ViewConstructor")
private class OrbView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var state = AgentState()
    private var flashing = false

    fun render(s: AgentState) {
        if (s.phase == state.phase && s.screenShare == state.screenShare && abs(s.level - state.level) < 0.02f) return
        state = s
        contentDescription = if (s.active) "Stop Max" else "Talk to Max"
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
        paint.color = if (flashing) Color.WHITE else phaseArgb(state.phase)
        paint.alpha = 90
        canvas.drawCircle(r, r, r * (0.8f + 0.2f * state.level), paint)
        paint.alpha = 255
        canvas.drawCircle(r, r, r * 0.68f, paint)
        if (state.screenShare) {
            // A red dot while Max can see the screen.
            paint.color = 0xFFEF4444.toInt()
            canvas.drawCircle(r * 1.6f, r * 0.4f, r * 0.28f, paint)
        }
    }
}

fun phaseArgb(p: AgentPhase): Int = when (p) {
    AgentPhase.Idle -> 0xFF5F6B7A
    AgentPhase.Connecting, AgentPhase.Reconnecting, AgentPhase.Ending -> 0xFFE0A030
    AgentPhase.Listening -> 0xFF3B82F6
    AgentPhase.Thinking -> 0xFFA855F7
    AgentPhase.Speaking -> 0xFF22C55E
    AgentPhase.Error -> 0xFFEF4444
}.toInt()
