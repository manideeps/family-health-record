package com.familyhealth.app.platform

import android.content.Context
import com.familyhealth.app.domain.logic.IapSchedule
import com.familyhealth.app.domain.logic.IapScheduleCatalog

object IapScheduleLoader {
    fun installFromAssets(context: Context) {
        if (IapSchedule.isInstalled()) return
        val raw = context.assets.open(ASSET).bufferedReader().use { it.readText() }
        IapSchedule.install(IapScheduleCatalog.parse(raw))
    }

    fun installFromClasspath() {
        if (IapSchedule.isInstalled()) return
        val raw = checkNotNull(javaClass.classLoader?.getResourceAsStream(ASSET)) { "Missing $ASSET on classpath" }
            .bufferedReader()
            .use { it.readText() }
        IapSchedule.install(IapScheduleCatalog.parse(raw))
    }

    private const val ASSET = "iap_schedule.json"
}
