package com.maxos.app.storage

import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/** A question put to the user on a separate screen. One at a time, so one answer can't approve two things. */
class ScreenPrompts {
    private class Open(val token: String) {
        val answer = CompletableDeferred<Boolean>()
        var close: (() -> Unit)? = null
    }

    @Volatile private var open: Open? = null
    private var count = 0

    /** True while a prompt is up: touches on it are not the user taking the phone back. */
    val busy: Boolean get() = open != null

    /** [show] opens the screen for a token. Refused, unanswered and unshowable all come back as false. */
    suspend fun ask(show: (token: String) -> Unit, timeoutMs: Long): Boolean {
        val request = synchronized(this) {
            if (open != null) return false
            Open("p${++count}").also { open = it }
        }
        return try {
            show(request.token)
            withTimeoutOrNull(timeoutMs) { request.answer.await() } ?: false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        } finally {
            val close = synchronized(this) {
                open = null
                request.close
            }
            close?.invoke()
        }
    }

    /** The screen says how to dismiss it. False when its question is no longer open. */
    @Synchronized
    fun onClose(token: String, close: () -> Unit): Boolean {
        val request = open?.takeIf { it.token == token } ?: return false
        request.close = close
        return true
    }

    @Synchronized
    fun answer(token: String, ok: Boolean) {
        open?.takeIf { it.token == token }?.answer?.complete(ok)
    }

    companion object {
        /** The app process's prompts, shared with the activity that shows them. */
        val shared = ScreenPrompts()
    }
}

/** Unlocks the vault by asking for the phone's own fingerprint or screen lock. */
class PromptAuthGate(
    private val prompts: ScreenPrompts,
    private val show: (token: String) -> Unit,
    private val timeoutMs: Long = TIMEOUT_MS
) : AuthGate {
    override suspend fun authenticate(): Boolean = prompts.ask(show, timeoutMs)

    companion object {
        /** Inside the router's budget for an approved action, so the prompt closes before the call is dropped. */
        const val TIMEOUT_MS = 45_000L
    }
}
