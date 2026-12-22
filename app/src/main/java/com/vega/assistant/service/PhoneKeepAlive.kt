package com.vega.assistant.service

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import com.vega.assistant.core.vegaRx

/**
 * "Fix lag" / "keep running": phones from Realme, OPPO and others stop background apps to save battery, which makes a voice assistant
 * feel stuck or deaf. Android lets only the user allow that, so Vega opens the right settings page and says what to switch on.
 */
object PhoneKeepAlive {
    private val ASK = vegaRx(
        """\b(fix|stop|reduce|remove) (?:the |my )?(?:lag|lagging|hang|hanging|stuck)\b|\bkeep \w+ (?:running|alive|awake)\b|""" +
            """\b(?:background|auto ?start|auto ?launch) (?:running|permission|settings?)\b|\boptimi[sz]e (?:my |this )?phone\b"""
    )

    fun handleCommand(c: Context, raw: String): String? {
        val t = raw.lowercase().replace(vegaRx("[.,!?]+"), " ").replace(vegaRx("\\s+"), " ").trim()
        if (t.split(" ").size > 9 || !ASK.containsMatchIn(t)) return null
        val ctx = c.applicationContext
        val ignoring = runCatching {
            (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(ctx.packageName)
        }.getOrDefault(false)
        val pkg = ctx.packageName
        val attempts = ArrayList<Intent>()
        // the phone-maker pages first (names differ by version, a missing one is simply skipped), then the standard ones
        attempts += Intent().setComponent(ComponentName("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"))
        attempts += Intent().setComponent(ComponentName("com.oplus.battery", "com.oplus.powermanager.fuelgaue.PowerUsageModelActivity"))
        if (!ignoring) attempts += Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$pkg"))
        attempts += Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))
        for (i in attempts) {
            val ok = runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
            if (ok) break
        }
        return "Opening the settings that keep me running. Please allow auto launch and background activity for me, set battery to unrestricted, " +
            "and lock me in the recent apps list (on realme UI: open recents, then pull my card down or tap its lock). " +
            "Also keep at least 10 GB of storage free: a nearly full phone is slow."
    }
}
