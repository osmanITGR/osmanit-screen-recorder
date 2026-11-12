package com.osmanit.smsrelay

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * One screen: is everything set up (SMS permission, battery saver, the website address), what is waiting,
 * and what happened lately. Opening it also runs a catch-up, so anything missed goes out straight away.
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        RelayJob.schedule(applicationContext)
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                Surface(Modifier.fillMaxSize()) { RelayScreen() }
            }
        }
    }
}

private val Good = Color(0xFF1E9E5A)

@Composable
private fun RelayScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }          // bumped to re-read everything
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var editingUrl by remember { mutableStateOf(false) }

    val smsGranted = remember(tick) { hasSmsPermission(context) }
    val batteryFree = remember(tick) { ignoresBatteryOptimizations(context) }
    val configured = remember(tick) { Relay.isConfigured(context) }
    val snapshot = remember(tick) { Relay.snapshot(context) }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        tick++
    }

    fun catchUp() {
        busy = true
        scope.launch {
            val waiting = withContext(Dispatchers.IO) {
                Relay.scanInbox(context)
                Relay.flush(context)
            }
            message = if (waiting == 0) "সব পাঠানো হয়েছে।" else "$waiting টি এখনো পাঠানো বাকি — ইন্টারনেট এলে নিজে থেকেই যাবে।"
            busy = false
            tick++
        }
    }

    // Re-read the state every few seconds (permissions may have changed in Settings), and catch up on opening
    LaunchedEffect(Unit) {
        if (hasSmsPermission(context)) catchUp()
        while (true) {
            delay(3_000)
            tick++
        }
    }

    Column(
        Modifier
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("OsmanIT SMS Relay", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(
            "bKash ও Nagad-এর পেমেন্ট SMS ওয়েবসাইটে পাঠায়, যাতে গ্রাহকের TrxID নিজে থেকেই যাচাই হয়। " +
                "অন্য কোনো SMS কোথাও যায় না।",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        val allGood = smsGranted && batteryFree && configured
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    if (allGood) "✔ চালু আছে" else "⚠ সেটআপ বাকি",
                    color = if (allGood) Good else MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Check(
                    ok = smsGranted,
                    title = "SMS পড়ার অনুমতি",
                    hint = "অনুমতি না দেওয়া গেলে (\"App was denied access\" / \"Restricted setting\"):\n" +
                        "১. নিচের \"অ্যাপ ইনফো খুলুন\" চাপুন\n" +
                        "২. উপরে ডানে ⋮ চাপুন → \"Allow restricted settings\" → ফোনের লক দিন\n" +
                        "৩. ব্যাক চেপে ফিরে এসে আবার \"অনুমতি দিন\" চাপুন",
                    action = "অনুমতি দিন",
                ) {
                    permissionLauncher.launch(arrayOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS))
                }
                if (!smsGranted) {
                    OutlinedButton(onClick = { openAppSettings(context) }) { Text("অ্যাপ ইনফো খুলুন") }
                }
                Check(
                    ok = batteryFree,
                    title = "ব্যাটারি সেভার থেকে মুক্ত",
                    hint = "নইলে ফোন কিছুক্ষণ পর অ্যাপটিকে ঘুম পাড়িয়ে দিতে পারে।",
                    action = "মুক্ত করুন",
                ) { requestBatteryExemption(context) }
                Check(
                    ok = configured,
                    title = "ওয়েবসাইটের ঠিকানা",
                    hint = "FORWARDER-URL.txt ফাইলের ঠিকানাটি বসান।",
                    action = if (editingUrl) null else "বদলান",
                ) { editingUrl = true }
                if (configured && !editingUrl) {
                    Text(maskedUrl(Relay.url(context)), style = MaterialTheme.typography.bodySmall)
                }
                if (editingUrl) UrlEditor(onDone = { editingUrl = false; tick++ })
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Xiaomi / Oppo / Vivo / Realme / Samsung ফোনে", fontWeight = FontWeight.Bold)
                Text(
                    "অ্যাপ সেটিংসে গিয়ে Autostart চালু করুন, আর Battery-তে \"No restrictions\" দিন। " +
                        "Recent apps থেকে অ্যাপটি লক (🔒) করে রাখলে আরও ভালো।",
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedButton(onClick = { openAppSettings(context) }) { Text("অ্যাপ সেটিংস খুলুন") }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { catchUp() }, enabled = !busy && smsGranted) { Text("এখনই পাঠান") }
            OutlinedButton(
                onClick = {
                    busy = true
                    scope.launch {
                        message = withContext(Dispatchers.IO) { Relay.testConnection(context) }.second
                        busy = false
                        tick++
                    }
                },
                enabled = !busy && configured,
            ) { Text("সংযোগ পরীক্ষা") }
        }
        message?.let { Text(it, fontWeight = FontWeight.Bold) }

        Text(
            "পাঠানো বাকি: ${snapshot.pending.size}   ·   মোট পাঠানো: ${snapshot.sentCount}",
            style = MaterialTheme.typography.titleSmall,
        )

        Text("সাম্প্রতিক", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        if (snapshot.log.isEmpty()) {
            Text("এখনো কিছু হয়নি।", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        snapshot.log.take(40).forEach { line ->
            Row {
                Text(Relay.timeText(line.at), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(8.dp))
                Text(line.text, style = MaterialTheme.typography.bodySmall,
                    color = if (line.ok) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error)
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Check(ok: Boolean, title: String, hint: String, action: String?, onAction: () -> Unit) {
    Column {
        Row {
            Text(if (ok) "✔" else "✖", color = if (ok) Good else MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(10.dp))
            Text(title, modifier = Modifier.weight(1f))
            if (!ok && action != null) TextButton(onClick = onAction) { Text(action) }
            if (ok && action == "বদলান") TextButton(onClick = onAction) { Text(action) }
        }
        if (!ok) Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun UrlEditor(onDone: () -> Unit) {
    val context = LocalContext.current
    var text by remember { mutableStateOf(Relay.url(context)) }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it.trim() },
        label = { Text("https://…/buy/sms.php?key=…") },
        modifier = Modifier.fillMaxWidth(),
    )
    Row {
        TextButton(onClick = onDone) { Text("বাতিল") }
        Button(
            enabled = text.startsWith("https://") && "key=" in text,
            onClick = {
                Relay.setUrl(context, text)
                onDone()
            },
        ) { Text("সংরক্ষণ") }
    }
}

/** The key is a password: shown only by its first and last few characters. */
private fun maskedUrl(url: String): String {
    val key = url.substringAfter("key=", "")
    if (key.length < 10) return url
    return url.substringBefore("key=") + "key=" + key.take(4) + "…" + key.takeLast(4)
}

private fun hasSmsPermission(context: Context): Boolean =
    listOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS).all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

private fun ignoresBatteryOptimizations(context: Context): Boolean =
    context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == true

@SuppressLint("BatteryLife") // This app's whole job is to be awake when an SMS arrives; it is never on Play
private fun requestBatteryExemption(context: Context) {
    val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
    runCatching { context.startActivity(intent) }.onFailure { openAppSettings(context) }
}

private fun openAppSettings(context: Context) {
    context.startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}
