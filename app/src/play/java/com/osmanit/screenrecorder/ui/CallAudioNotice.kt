package com.osmanit.screenrecorder.ui

import android.content.Context
import android.telephony.TelephonyManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import com.osmanit.screenrecorder.theme.Gold
import java.util.Locale

/**
 * Play edition: tells people up front that this version records no call audio, so they don't find out from a
 * silent recording. Bengali in Bangladesh and English elsewhere, whatever language the phone itself is set to.
 *
 * It says why and nothing more. It names no other edition and offers no way to get one: a Play app may neither
 * point people at an APK of itself nor steer them to a purchase made outside Google Play.
 */
@Composable
fun CallAudioNotice() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    var dismissed by remember { mutableStateOf(prefs.getBoolean(KEY_DISMISSED, false)) }
    if (dismissed) return
    val bangla = remember { prefersBangla(context) }

    PremiumCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Rounded.Info, contentDescription = null, tint = Gold, modifier = Modifier.size(22.dp))
                Text(if (bangla) TITLE_BN else TITLE_EN, style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (bangla) BODY_BN else BODY_EN,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (bangla) MORE_BN else MORE_EN,
                style = MaterialTheme.typography.bodyMedium,
                color = Gold,
            )
            TextButton(
                onClick = {
                    prefs.edit { putBoolean(KEY_DISMISSED, true) }
                    dismissed = true
                },
                modifier = Modifier.align(Alignment.End),
            ) {
                Text(if (bangla) OK_BN else OK_EN, color = Gold)
            }
        }
    }
    Spacer(Modifier.height(16.dp))
}

/**
 * Bangladesh by SIM, then by network, then by the phone's region setting; a phone set to Bengali gets Bengali
 * wherever it is. Many phones in Bangladesh run in English, which is why the language alone isn't enough.
 */
private fun prefersBangla(context: Context): Boolean {
    if (Locale.getDefault().language == "bn") return true
    val telephony = context.getSystemService(TelephonyManager::class.java)
    val country = sequenceOf(
        runCatching { telephony?.simCountryIso }.getOrNull(),
        runCatching { telephony?.networkCountryIso }.getOrNull(),
        Locale.getDefault().country,
    ).firstOrNull { !it.isNullOrBlank() }
    return country.equals("bd", ignoreCase = true)
}

private const val PREFS = "play_notices"
private const val KEY_DISMISSED = "call_audio_notice_dismissed"

// Kept here rather than in values-bn: the language follows the country, not the phone's language setting
private const val TITLE_BN = "ভিডিও কলের অডিও"
private const val BODY_BN = "Android ও Google Play-এর নিয়মের কারণে এই সংস্করণে ভিডিও কল বা ফোন কলের অডিও রেকর্ড করা যায় না। কল চলাকালীন রেকর্ড করলে স্ক্রিনের ভিডিও ঠিকই আসবে, তবে কলের শব্দ থাকবে না।"
private const val OK_BN = "বুঝেছি"
private const val TITLE_EN = "Video-call audio"
private const val BODY_EN = "Because of Android and Google Play rules, this version can't record the audio of video calls or phone calls. If you record during a call, the screen is captured but the call's sound isn't."
private const val OK_EN = "Got it"
// Plain words, on purpose: no address, no link, no mention of another edition or a purchase (see above). The
// website itself is one tap away in Settings › About, like in any app.
private const val MORE_BN = "বিস্তারিত জানতে আমাদের ওয়েবসাইটে ভিজিট করুন।"
private const val MORE_EN = "For more details, visit our website."
