package com.bhinneka.capai

import android.app.Application

class CapAiApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
    }
}
