package com.osmanit.screenrecorder.util

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.osmanit.screenrecorder.R

/** The developer's contact details, the same in every OsmanIT app, and the actions that open them. */
object OsmanIT {
    const val BRAND_NAME = "OsmanIT"
    const val SUPPORT_EMAIL = "osmanitgr@gmail.com"
    const val WHATSAPP_NUMBER = "+8801625251930"
    const val WEBSITE_LABEL = "www.osmanit.online"
    private const val WHATSAPP_LINK = "https://wa.me/8801625251930"
    private const val WEBSITE = "https://www.osmanit.online"

    /** Opens the mail app addressed to support, with the app and version in the subject so requests can be triaged. */
    fun emailSupport(context: Context) {
        val subject = "${context.getString(R.string.app_name)} ${appVersion(context)} — support"
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
            .putExtra(Intent.EXTRA_EMAIL, arrayOf(SUPPORT_EMAIL))
            .putExtra(Intent.EXTRA_SUBJECT, subject)
        launch(context, intent)
    }

    /** Opens a WhatsApp chat with support (the wa.me link also works in a browser when WhatsApp isn't installed). */
    fun whatsAppSupport(context: Context) = launch(context, Intent(Intent.ACTION_VIEW, Uri.parse(WHATSAPP_LINK)))

    /** Opens the developer's home page. The ordinary "our website" link an app's About section carries. */
    fun openWebsite(context: Context) = launch(context, Intent(Intent.ACTION_VIEW, Uri.parse(WEBSITE)))

    /**
     * Sends the Play page to a friend through any app. utm_source=share_app shows up in Play Console's
     * acquisition report, so installs that came from this button can be counted.
     */
    fun shareApp(context: Context) {
        val link = "https://play.google.com/store/apps/details?id=com.osmanit.screenrecorder" +
            "&referrer=utm_source%3Dshare_app%26utm_medium%3Din_app"
        val text = context.getString(R.string.share_app_message, link)
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        launch(context, Intent.createChooser(send, context.getString(R.string.about_share_app)))
    }

    /** Opens the developer's page on Google Play, with every OsmanIT app. */
    fun openMoreApps(context: Context) =
        launch(context, Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/developer?id=OsmanIT")))

    fun appVersion(context: Context): String =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()

    private fun launch(context: Context, intent: Intent) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(context, R.string.error_no_app, Toast.LENGTH_SHORT).show()
        }
    }
}
