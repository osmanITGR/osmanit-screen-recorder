package com.osmanit.screenrecorder.util

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.net.toUri

/** Device and vendor differences the app has to work around to run on every phone. */
object DeviceCompat {

    val supportsInternalAudio: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    val isXiaomiFamily: Boolean
        get() = listOf(Build.MANUFACTURER, Build.BRAND).any { it.lowercase() in XIAOMI_BRANDS }

    /** Vendors known to kill long-running background work unless the user allows it per app. */
    val hasAggressiveBackgroundLimits: Boolean
        get() = listOf(Build.MANUFACTURER, Build.BRAND).any { it.lowercase() in AGGRESSIVE_BRANDS }

    val manufacturerName: String get() = Build.MANUFACTURER.replaceFirstChar { it.uppercase() }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) ?: true

    /** Opens the battery optimization list (no special permission needed, unlike the direct request dialog). */
    @SuppressLint("BatteryLife")
    fun openBatteryOptimizationSettings(context: Context) {
        if (!start(context, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))) openAppDetails(context)
    }

    /** MIUI/HyperOS keep "Display pop-up windows while running in background" and Autostart on their own screen. */
    fun openXiaomiPermissions(context: Context) {
        val editor = Intent("miui.intent.action.APP_PERM_EDITOR")
            .setComponent(ComponentName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity"))
            .putExtra("extra_pkgname", context.packageName)
        if (!start(context, editor)) openAppDetails(context)
    }

    fun openNotificationSettings(context: Context) {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        } else {
            appDetailsIntent(context)
        }
        if (!start(context, intent)) openAppDetails(context)
    }

    fun openAppDetails(context: Context) {
        start(context, appDetailsIntent(context))
    }

    private fun appDetailsIntent(context: Context) =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())

    private fun start(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: SecurityException) {
        false
    }

    private val XIAOMI_BRANDS = setOf("xiaomi", "redmi", "poco")
    private val AGGRESSIVE_BRANDS = XIAOMI_BRANDS + setOf(
        "oppo", "realme", "oneplus", "vivo", "iqoo", "huawei", "honor", "meizu", "asus", "tecno", "infinix", "itel", "samsung",
    )
}
