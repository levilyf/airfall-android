package com.airfall.agent

import android.app.Application
import android.content.Context

class AirfallApp : Application() {
    override fun onCreate() {
        super.onCreate()
        context = applicationContext
    }

    companion object {
        lateinit var context: Context
            private set
    }
}
