package com.klsbeauty.app

import android.app.Application
import com.klsbeauty.app.notify.Notifications

class KlsApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        Notifications.createChannels(this)
        Notifications.scheduleWork(this)
        com.klsbeauty.app.ai.GerenteWorker.programar(this)
    }
}
