package com.enhancedbass.app

import android.content.Context
import com.enhancedbass.app.analysis.BassAnalyzer
import com.enhancedbass.app.data.HapticCache
import com.enhancedbass.app.data.HapticProjectStore
import com.enhancedbass.app.data.LibraryRepository
import com.enhancedbass.app.data.ManualTapStore
import com.enhancedbass.app.haptics.HapticDevice
import com.enhancedbass.app.live.LiveStateHolder
import com.enhancedbass.app.playback.PlaybackVisibility
import com.enhancedbass.app.settings.SettingsRepository
import com.enhancedbass.app.update.UpdateManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val settings = SettingsRepository(appContext)
    val cache = HapticCache(appContext)
    val manualTaps = ManualTapStore(appContext)
    val projects = HapticProjectStore(appContext)
    val device = HapticDevice(appContext)
    val playbackVisibility = PlaybackVisibility()
    val live = LiveStateHolder()
    val updates = UpdateManager(appContext, settings, scope)
    val library = LibraryRepository(
        context = appContext,
        cache = cache,
        manualTaps = manualTaps,
        projects = projects,
        analyzer = BassAnalyzer(appContext, settings),
        scope = scope,
    )
}
