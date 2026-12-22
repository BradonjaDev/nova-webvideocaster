package dev.bradonja.novacast

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner

class NovaCastApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.session.initialize()
        // Device discovery follows the app's visibility: on in the foreground, off in the background.
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) = container.devices.start()
            override fun onStop(owner: LifecycleOwner) {
                container.devices.setActiveScan(false)
                container.devices.stop()
            }
        })
    }
}
