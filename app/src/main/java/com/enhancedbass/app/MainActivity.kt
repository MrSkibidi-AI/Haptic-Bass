package com.enhancedbass.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.enhancedbass.app.ui.AppRoot
import com.enhancedbass.app.ui.theme.EnhancedBassTheme

class MainActivity : ComponentActivity() {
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
