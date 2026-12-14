package com.hypewake.app

import android.app.Application
import android.os.Build
import com.hypewake.app.alarm.AlarmRepository
import com.hypewake.app.alarm.AlarmNotifications
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class HypeWakeApplication : Application() {
    val alarmRepository by lazy { AlarmRepository(this) }
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= 26) AlarmNotifications.createChannels(this)
    }
}
