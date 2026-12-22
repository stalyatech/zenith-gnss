package io.zenithgnss

import android.app.Application

class ZenithApp : Application() {
    lateinit var receiver: Receiver
        private set

    override fun onCreate() {
        super.onCreate()
        receiver = Receiver(this)
    }
}
