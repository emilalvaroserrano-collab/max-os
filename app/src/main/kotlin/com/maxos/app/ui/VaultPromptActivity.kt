package com.maxos.app.ui

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import com.maxos.app.access.MaxOsAccessibilityService
import com.maxos.app.storage.AuthGate
import com.maxos.app.storage.PromptAuthGate
import com.maxos.app.storage.ScreenPrompts
import java.util.concurrent.ConcurrentHashMap

/**
 * The vault's two windows over whatever app is in front: the fingerprint or screen-lock prompt, and a saved
 * password shown for 30 seconds. Screenshots are blocked for both.
 */
class VaultPromptActivity : ComponentActivity() {
    private val cancel = CancellationSignal()
    private var token = ""
    private var revealing = false
    private val credential = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        done(it.resultCode == Activity.RESULT_OK)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        token = intent.getStringExtra(EXTRA_TOKEN).orEmpty()
        val secret = secrets.remove(token)
        when {
            secret != null -> show(secret)
            !ScreenPrompts.shared.onClose(token) { runOnUiThread { finish() } } -> finish()
            savedInstanceState == null -> authenticate()
        }
    }

    override fun onStop() {
        super.onStop()
        if (revealing) finish()
    }

    override fun onDestroy() {
        if (isFinishing) {
            cancel.cancel()
            ScreenPrompts.shared.answer(token, false)
        }
        super.onDestroy()
    }

    private fun done(ok: Boolean) {
        ScreenPrompts.shared.answer(token, ok)
        finish()
    }

    private fun authenticate() {
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (!keyguard.isDeviceSecure) {
            Toast.makeText(this, "Set a screen lock to use Max Vault.", Toast.LENGTH_LONG).show()
            done(false)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            biometric()
        } else {
            @Suppress("DEPRECATION")
            val ask = keyguard.createConfirmDeviceCredentialIntent(TITLE, null)
            if (ask == null) done(false) else credential.launch(ask)
        }
    }

    /** Fingerprint or face, falling back to the screen lock. */
    @RequiresApi(Build.VERSION_CODES.Q)
    private fun biometric() {
        val builder = BiometricPrompt.Builder(this).setTitle(TITLE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setAllowedAuthenticators(Authenticators.BIOMETRIC_STRONG or Authenticators.DEVICE_CREDENTIAL)
        } else {
            @Suppress("DEPRECATION")
            builder.setDeviceCredentialAllowed(true)
        }
        val result = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = done(true)
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = done(false)
        }
        builder.build().authenticate(cancel, mainExecutor, result)
    }

    private fun show(secret: Pair<String, String>) {
        revealing = true
        val (label, value) = secret
        val view = SecretView(this, label, value)
        val margin = (24 * resources.displayMetrics.density).toInt()
        val frame = FrameLayout(this)
        frame.setBackgroundColor(SCRIM)
        frame.setOnClickListener { finish() }
        frame.addView(view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply { setMargins(margin, margin, margin, margin) })
        setContentView(frame)
        view.postDelayed({ finish() }, SHOWN_MS)
        ScreenPrompts.shared.answer(token, true)
    }

    /**
     * Draws the password as pixels. A text view would put it in the accessibility tree, where Max's own
     * screen reader, and so the model, could read it.
     */
    private class SecretView(context: Context, private val label: String, private val value: String) : View(context) {
        private val density = resources.displayMetrics.density
        private val pad = (20 * density).toInt()
        private val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 20 * density
        }
        private var text: StaticLayout? = null

        init {
            contentDescription = "Saved password shown on screen. Tap to close."
            background = GradientDrawable().apply {
                setColor(CARD)
                cornerRadius = 18 * density
            }
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = MeasureSpec.getSize(widthMeasureSpec)
            val content = "$label\n\n$value\n\nCloses in 30 seconds. Tap to close now."
            val layout = StaticLayout.Builder.obtain(content, 0, content.length, paint, (width - pad * 2).coerceAtLeast(1))
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .build()
            text = layout
            setMeasuredDimension(width, layout.height + pad * 2)
        }

        override fun onDraw(canvas: Canvas) {
            canvas.translate(pad.toFloat(), pad.toFloat())
            text?.draw(canvas)
        }
    }

    companion object {
        private const val EXTRA_TOKEN = "token"
        private const val TITLE = "Unlock Max Vault"
        private const val SHOWN_MS = 30_000L
        private const val SHOW_TIMEOUT_MS = 3_000L
        private const val SCRIM = 0xB3000000.toInt()
        private const val CARD = 0xFF1C1F24.toInt()

        /** Values waiting to be drawn, by token. Kept in memory so a password never travels in an Intent. */
        private val secrets = ConcurrentHashMap<String, Pair<String, String>>()

        fun gate(context: Context): AuthGate = PromptAuthGate(ScreenPrompts.shared, { token -> open(context, token) })

        /** True once the value is on screen. */
        suspend fun reveal(context: Context, label: String, value: String): Boolean {
            var shownAs: String? = null
            return try {
                ScreenPrompts.shared.ask({ token ->
                    shownAs = token
                    secrets[token] = label to value
                    open(context, token)
                }, SHOW_TIMEOUT_MS)
            } finally {
                shownAs?.let(secrets::remove)
            }
        }

        /** From a screen when there is one; otherwise from the accessibility service, which may start it from the background. */
        private fun open(context: Context, token: String) {
            val from = context as? Activity ?: MaxOsAccessibilityService.instance.value ?: context
            val intent = Intent(from, VaultPromptActivity::class.java).putExtra(EXTRA_TOKEN, token)
            if (from !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            from.startActivity(intent)
        }
    }
}
