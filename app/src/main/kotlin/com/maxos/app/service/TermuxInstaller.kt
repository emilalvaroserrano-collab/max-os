package com.maxos.app.service

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.maxos.app.brains.Termux
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

object TermuxInstaller {
    private const val TAG = "TermuxInstaller"

    /** Starts the installation flow. Returns immediately; results are delivered via the callback on the main thread. */
    fun start(
        context: Context,
        callback: (String) -> Unit
    ) {
        Log.d(TAG, "Starting Termux installation flow")
        Thread {
            // Check if Termux is already installed
            val installed = Termux.isInstalled(context.applicationContext)
            val result = if (installed) {
                "Termux is already installed. Ready to start gateway."
            } else {
                "Termux is not installed.\n\nTap «Get Termux» to open the F-Droid store page.\nInstall Termux, then return to Max OS and tap «Start gateway»."
            }
            Handler(Looper.getMainLooper()).post { callback(result) }
        }.start()
    }
}
