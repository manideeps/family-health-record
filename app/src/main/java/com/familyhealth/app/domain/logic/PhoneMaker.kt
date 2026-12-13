package com.familyhealth.app.domain.logic

/**
 * What to tell the owner of a phone whose maker adds its own "autostart" switch on top of Android's battery setting
 * (spec 6.18 R2). [maker] is the name shown to the person; [path] is where to find the switch, worded loosely because
 * the menu names change between OS versions. Guidance text only: nothing here opens a vendor screen.
 */
data class AutostartAdvice(val maker: String, val path: String)

object PhoneMaker {
    /** The advice for [manufacturer] (`Build.MANUFACTURER`, any case), or null for makers without a separate autostart switch. */
    fun autostartAdvice(manufacturer: String): AutostartAdvice? = when (manufacturer.trim().lowercase()) {
        "xiaomi", "redmi", "poco" ->
            AutostartAdvice("Xiaomi", "Settings → Apps → Manage apps → Family Health → Autostart: on")
        "oppo" ->
            AutostartAdvice("Oppo", "Settings → Apps → App management → Family Health → Auto-launch (Allow auto-start): on")
        "realme" ->
            AutostartAdvice("Realme", "Settings → Apps → App management → Family Health → Auto-launch (Allow auto-start): on")
        "oneplus" ->
            AutostartAdvice("OnePlus", "Settings → Apps → App management → Family Health → Battery → Allow background activity")
        "vivo", "iqoo" ->
            AutostartAdvice("Vivo", "Settings → Apps → Autostart → Family Health: on (or iManager → App manager → Autostart)")
        else -> null
    }
}
