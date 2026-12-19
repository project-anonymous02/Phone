package com.phone

import android.app.Application

class PhoneApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        if (DeviceCredentialStore.read(this) != null) {
            DeviceQueueScheduler.schedule(this)
            DeviceQueueScheduler.resumeApprovedActions(this)
        }
    }
}
