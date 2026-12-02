package com.czy.timetable

import android.app.Application
import com.czy.timetable.di.AppContainer
import com.czy.timetable.di.DefaultAppContainer
import com.google.android.gms.ads.MobileAds

class BaseApplication : Application() {
    lateinit var container: AppContainer
    override fun onCreate() {
        super.onCreate()
        container = DefaultAppContainer(this)
        if (AdManager.isEnabled()) {
            MobileAds.initialize(this)
        }
    }
}
