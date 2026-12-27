package com.furcord

import android.app.Application
import com.furcord.platform.AndroidNotifier
import com.furcord.platform.AppContext

class FurcordApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppContext.app = this
        AndroidNotifier.install(this)
    }
}
