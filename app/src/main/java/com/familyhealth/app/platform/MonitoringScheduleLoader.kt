package com.familyhealth.app.platform

import android.content.Context
import com.familyhealth.app.domain.logic.MonitoringSchedule
import com.familyhealth.app.domain.logic.MonitoringScheduleCatalog

object MonitoringScheduleLoader {
    fun installFromAssets(context: Context) {
        if (MonitoringSchedule.isInstalled()) return
        val raw = context.assets.open(ASSET).bufferedReader().use { it.readText() }
        MonitoringSchedule.install(MonitoringScheduleCatalog.parse(raw))
    }

    fun installFromClasspath() {
        if (MonitoringSchedule.isInstalled()) return
        val raw = checkNotNull(javaClass.classLoader?.getResourceAsStream(ASSET)) { "Missing $ASSET on classpath" }
            .bufferedReader()
            .use { it.readText() }
        MonitoringSchedule.install(MonitoringScheduleCatalog.parse(raw))
    }

    private const val ASSET = "monitoring_schedule.json"
}
