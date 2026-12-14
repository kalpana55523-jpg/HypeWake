package com.hypewake.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.hypewake.app.alarm.AlarmOperations
import com.hypewake.app.alarm.AlarmRuntime
import com.hypewake.app.ui.HypeWakeApp
import com.hypewake.app.ui.theme.HypeWakeTheme
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            HypeWakeTheme {
                HypeWakeApp((application as HypeWakeApplication).alarmRepository)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val app = application as HypeWakeApplication
        app.applicationScope.launch {
            val dao = app.alarmRepository.dao
            AlarmOperations.lock.withLock {
                AlarmRuntime.reconcile(this@MainActivity, dao, resumeRinging = true)
            }
        }
    }
}
