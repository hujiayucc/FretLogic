package com.hujiayucc.fretlogic

import android.app.Application
import android.media.session.MediaController
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hujiayucc.fretlogic.application.AppContainer

class FretLogicApplication : Application() {
    internal var musicController by mutableStateOf<MediaController?>(null)
    internal var backgroundUnavailable by mutableStateOf(false)
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
