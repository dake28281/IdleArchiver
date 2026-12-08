package com.idlearchiver

import android.app.Application
import com.idlearchiver.archive.ArchiveWorker

class IdleApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ArchiveWorker.schedule(this)
    }
}
