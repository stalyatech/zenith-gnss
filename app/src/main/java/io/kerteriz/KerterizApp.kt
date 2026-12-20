package io.kerteriz

import android.app.Application

class KerterizApp : Application() {
    lateinit var receiver: Receiver
        private set

    override fun onCreate() {
        super.onCreate()
        receiver = Receiver(this)
    }
}
