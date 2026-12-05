package com.hujiayucc.fretlogic

import android.app.Application
import com.hujiayucc.fretlogic.application.AppContainer

class FretLogicApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
