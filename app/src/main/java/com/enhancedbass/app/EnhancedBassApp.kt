package com.enhancedbass.app

import android.app.Application

class EnhancedBassApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
