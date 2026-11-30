package com.ogomez92.vibessh

import android.app.Application
import com.ogomez92.vibessh.ssh.SecurityProviders

class VibeSshApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        SecurityProviders.install()
        container = AppContainer(this)
    }
}
