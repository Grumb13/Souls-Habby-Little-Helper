package dev.grumb13.soulshelper

import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import dev.grumb13.soulshelper.bubble.HelperService
import dev.grumb13.soulshelper.bubble.SessionController.Surface
import dev.grumb13.soulshelper.game.Board
import dev.grumb13.soulshelper.game.Compare
import dev.grumb13.soulshelper.game.LuckyTable
import dev.grumb13.soulshelper.game.Native

/** Handlinger fra appens skærme: start værktøj eller testbænk, åbn systemets sider og tjek tilladelser. */

internal fun MainActivity.startTool(tool: ToolId) {
    if (!serviceEnabled() || !HelperService.connected) {
        Toast.makeText(
            this,
            if (serviceEnabled()) "The Souls Helper service has stopped. Turn it off and on again"
            else "Turn on the Souls Helper accessibility service first",
            Toast.LENGTH_LONG
        ).show()
        openAccessibility(); return
    }
    val launch = packageManager.getLaunchIntentForPackage(Prefs.SOULS_PACKAGE)
    if (launch == null) {
        Toast.makeText(this, "Souls not found. Install the game first", Toast.LENGTH_LONG).show()
        return
    }
    prefs.bubbleOn = true
    HelperService.requestStart(tool, Surface.SOULS)
    // Åbn spillet; boblen starter værktøjet, når spillet er fremme.
    startActivity(launch)
}

internal fun MainActivity.openTest(tool: ToolId) {
    if (!serviceEnabled() || !HelperService.connected) {
        Toast.makeText(
            this,
            if (serviceEnabled()) "The Souls Helper service has stopped. Turn it off and on again"
            else "Turn on the Souls Helper accessibility service first",
            Toast.LENGTH_LONG
        ).show()
        openAccessibility(); return
    }
    prefs.bubbleOn = true
    HelperService.requestStart(tool, Surface.PRACTICE)
    startActivity(Intent(this, TestBenchActivity::class.java).putExtra(TestBenchActivity.EXTRA_TOOL, tool.name))
}

internal fun MainActivity.openAccessibility() {
    open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
}

internal fun MainActivity.openAppInfo() {
    open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
}

/** Nogle telefoner mangler siden; det må ikke vælte appen. */
internal fun MainActivity.open(
    i: Intent,
    failureMessage: String = "Couldn't open this page. Find it in Android Settings"
) {
    runCatching {
        startActivity(i)
    }.onFailure {
        Toast.makeText(this, failureMessage, Toast.LENGTH_LONG).show()
    }
}

internal fun MainActivity.serviceEnabled(): Boolean {
    val me = ComponentName(this, HelperService::class.java)
    val list =
        Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
    return list.split(':').any { ComponentName.unflattenFromString(it) == me }
}

internal fun MainActivity.soulsInstalled() =
    runCatching { packageManager.getPackageInfo(Prefs.SOULS_PACKAGE, 0) }.isSuccess

internal fun MainActivity.batteryOk() =
    getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

/** Mål Kotlin- og Rust-tider for de samme brætter i baggrunden og vis forskellen i testversionens målinger. */
internal fun MainActivity.compareSpeed() {
    if (comparing) return
    comparing = true
    Toast.makeText(this, "Comparing. This takes a few seconds", Toast.LENGTH_LONG).show()
    val b = windowManager.maximumWindowMetrics.bounds
    Thread {
        val text = runCatching {
            Compare.run(b.width(), b.height(), assets.open(LuckyTable.asset(Board.CELLS)).use {
                it.readBytes()
            }).joinToString("\n")
        }.getOrElse { "Failed: $it" }
        Log.i("SoulsHelper", "compare\n$text")
        runOnUiThread {
            comparing = false
            if (!isDestroyed && !isFinishing) { compared = text; refreshSettings() }
        }
    }.start()
}

/** Teksten "Copy" lægger i udklipsholderen: målte tider, enhed og værktøjernes tal. */
internal fun MainActivity.speedReport(): String {
    val b = windowManager.maximumWindowMetrics.bounds
    val chip = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}" else Build.HARDWARE
    val head =
        "Souls Helper ${packageManager.getPackageInfo(packageName, 0).versionName}\n${Build.MANUFACTURER} " +
            "${Build.MODEL} · $chip · Android ${Build.VERSION.RELEASE} · ${b.width()}x${b.height()}"
    return head + "\nTools use ${if (Native.on) "Rust" else "Kotlin"}" + compared?.let {
        "\n\n$it"
    }.orEmpty() + Content.tools.joinToString("") { ev ->
        Speed.lines(ev.tool!!).takeIf { it.isNotEmpty() }?.joinToString("\n", "\n\n${ev.name}\n").orEmpty()
    }
}
