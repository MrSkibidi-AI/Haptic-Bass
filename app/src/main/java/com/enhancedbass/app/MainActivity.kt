package com.enhancedbass.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.enhancedbass.app.ui.AppRoot
import com.enhancedbass.app.ui.theme.EnhancedBassTheme

class MainActivity : ComponentActivity() {
    private val container get() = (application as EnhancedBassApp).container
    private val handler = Handler(Looper.getMainLooper())
    private var started = false
    private val stopCheck = Runnable {
        if (started) return@Runnable
        val interactive = getSystemService(PowerManager::class.java)?.isInteractive ?: true
        // Screen-off playback keeps its haptics; leaving the app does not.
        container.playbackVisibility.setVisible(!interactive)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            EnhancedBassTheme {
                AppRoot()
            }
        }
        if (savedInstanceState == null) handleSharedAudio(intent)
    }

    override fun onStart() {
        super.onStart()
        started = true
        handler.removeCallbacks(stopCheck)
        container.playbackVisibility.setVisible(true)
    }

    override fun onStop() {
        started = false
        if (!isChangingConfigurations) handler.postDelayed(stopCheck, 300L)
        super.onStop()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val handled = super.dispatchTouchEvent(ev)
        // Another touch vibration can cancel ours on a single-client motor.
        if (ev.actionMasked == MotionEvent.ACTION_UP ||
            ev.actionMasked == MotionEvent.ACTION_CANCEL
        ) {
            container.device.notifyInteraction()
        }
        return handled
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleSharedAudio(intent)
    }

    private fun handleSharedAudio(intent: Intent?) {
        if (intent == null) return
        if (intent.action != Intent.ACTION_SEND && intent.action != Intent.ACTION_SEND_MULTIPLE) {
            return
        }

        val uris = buildList {
            streamExtras(intent).forEach { uri -> if (uri.scheme != null) add(uri) }
            intent.clipData?.let { clip ->
                for (i in 0 until clip.itemCount) {
                    clip.getItemAt(i).uri?.let { uri -> if (uri.scheme != null) add(uri) }
                }
            }
        }.distinct()
        Log.i("EnhancedBass", "Shared audio intent: ${uris.size} file(s)")
        if (uris.isEmpty()) return
        (application as EnhancedBassApp).container.library.importShared(uris)
    }

    private fun streamExtras(intent: Intent): List<Uri> {
        val single = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        val multiple = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
        }
        return buildList {
            single?.let(::add)
            multiple?.let(::addAll)
            // Some senders only put the stream URI in the intent data.
            intent.data?.let(::add)
        }
    }
}
