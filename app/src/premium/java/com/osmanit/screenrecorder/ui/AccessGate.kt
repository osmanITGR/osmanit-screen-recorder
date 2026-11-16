package com.osmanit.screenrecorder.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.osmanit.screenrecorder.R
import com.osmanit.screenrecorder.licence.Licence
import com.osmanit.screenrecorder.theme.Gold
import com.osmanit.screenrecorder.theme.GoldContainer
import com.osmanit.screenrecorder.update.PremiumUpdater
import com.osmanit.screenrecorder.update.UpdateGate
import com.osmanit.screenrecorder.util.OsmanIT
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Premium edition: nothing in this app works until it is paid for. Anyone who doesn't want to pay is pointed
 * to the free Play edition instead. A copy older than the site's `minVersionCode` is stopped too, until it
 * updates (see [UpdateGate]); that check comes first, so nobody pays inside a version that is being retired.
 *
 * The screens here are the only way past; [AppAccess] closes the side doors (tiles, shortcuts, call recording).
 */
@Composable
fun AccessGate(content: @Composable () -> Unit) {
    val context = LocalContext.current
    var updateRequired by remember { mutableStateOf(UpdateGate.isRequired(context)) }
    var unlocked by remember { mutableStateOf(Licence.isUnlocked(context)) }
    var latest by remember { mutableStateOf<PremiumUpdater.Release?>(null) }

    // Every launch asks the site whether this version is still allowed; offline, the last answer stands
    LaunchedEffect(Unit) {
        latest = withContext(Dispatchers.IO) { UpdateGate.refresh(context) }
        updateRequired = UpdateGate.isRequired(context)
    }
    // A plan can run out while the app sits in the background
    LifecycleResumeEffect(Unit) {
        unlocked = Licence.isUnlocked(context)
        updateRequired = UpdateGate.isRequired(context)
        onPauseOrDispose { }
    }

    when {
        updateRequired -> UpdateRequiredScreen(latest)
        !unlocked -> LockedScreen(onUnlocked = { unlocked = Licence.isUnlocked(context) })
        else -> content()
    }
}

/** For the ways in that skip the main screen. False sends the user to the main screen, which explains why. */
object AppAccess {
    fun isOpen(context: Context): Boolean = Licence.isUnlocked(context) && !UpdateGate.isRequired(context)
}

@Composable
private fun LockedScreen(onUnlocked: () -> Unit) {
    val context = LocalContext.current
    val status = remember { Licence.status(context) }
    val deviceId = remember { Licence.deviceId(context) }
    var buying by remember { mutableStateOf(false) }

    GateFrame(
        icon = Icons.Rounded.Lock,
        title = stringResource(if (status is Licence.Status.Expired) R.string.gate_expired_title else R.string.gate_locked_title),
        body = stringResource(R.string.gate_locked_body),
    ) {
        Text(
            text = stringResource(R.string.gate_plans),
            style = MaterialTheme.typography.titleSmall,
            color = Gold,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(20.dp))
        GoldButton(stringResource(R.string.gate_buy_action)) { buying = true }
        Spacer(Modifier.height(12.dp))
        OutlinedButton(onClick = { openPlayEdition(context) }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.gate_play_action), modifier = Modifier.padding(vertical = 6.dp))
        }
        Text(
            text = stringResource(R.string.gate_play_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        )
        Spacer(Modifier.height(20.dp))
        TextButton(onClick = { OsmanIT.whatsAppSupport(context) }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.gate_help_action))
        }
        Text(
            text = deviceId,
            style = MaterialTheme.typography.titleMedium,
            fontFamily = FontFamily.Monospace,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
        Text(
            text = stringResource(R.string.gate_device_id_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }

    if (buying) {
        BuyDialog(
            status = status,
            onDismiss = { buying = false },
            onUnlocked = {
                buying = false
                onUnlocked()
            },
        )
    }
}

@Composable
private fun UpdateRequiredScreen(known: PremiumUpdater.Release?) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var release by remember(known) { mutableStateOf(known) }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var error by remember { mutableStateOf<Int?>(null) }

    fun update() {
        error = null
        // Android won't let any app install without this grant; the user comes back here after giving it
        if (PremiumUpdater.needsInstallPermission(context)) {
            PremiumUpdater.requestInstallPermission(context)
            return
        }
        busy = true
        progress = 0f
        scope.launch {
            val target = release ?: withContext(Dispatchers.IO) { UpdateGate.refresh(context) }.also { release = it }
            if (target == null) {
                busy = false
                error = R.string.update_error_network
                return@launch
            }
            val failure = withContext(Dispatchers.IO) {
                PremiumUpdater.downloadAndInstall(context, target) { progress = it }
            }
            busy = false
            error = failure
        }
    }

    GateFrame(
        icon = Icons.Rounded.SystemUpdate,
        title = stringResource(R.string.gate_update_title),
        body = release?.notes?.takeIf { it.isNotBlank() } ?: stringResource(R.string.gate_update_body),
    ) {
        if (busy) {
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
            Text(
                text = stringResource(R.string.update_downloading),
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
        } else {
            GoldButton(
                stringResource(if (PremiumUpdater.needsInstallPermission(context)) R.string.update_allow else R.string.gate_update_action),
                onClick = ::update,
            )
        }
        error?.let {
            Text(
                text = stringResource(it),
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            )
        }
        Spacer(Modifier.height(20.dp))
        TextButton(onClick = { OsmanIT.whatsAppSupport(context) }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.gate_help_action))
        }
    }
}

/** The shared shape of both pages: an icon, a title and a message, then whatever the page offers. */
@Composable
private fun GateFrame(icon: ImageVector, title: String, body: String, actions: @Composable () -> Unit) {
    // Nothing above this page sets a text colour (the app's Scaffold isn't here), so it would fall back to black
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
        GateColumn(icon, title, body, actions)
    }
}

@Composable
private fun GateColumn(icon: ImageVector, title: String, body: String, actions: @Composable () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxSize()
            .premiumBackground()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 32.dp),
    ) {
        Surface(shape = CircleShape, color = GoldContainer, modifier = Modifier.size(72.dp)) {
            Icon(icon, contentDescription = null, tint = Gold, modifier = Modifier.padding(18.dp))
        }
        Spacer(Modifier.height(20.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = body,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Column(Modifier.fillMaxWidth()) { actions() }
    }
}

@Composable
private fun GoldButton(text: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color(0xFF2A1E00)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(text, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 6.dp))
    }
}

private const val PLAY_PACKAGE = "com.osmanit.screenrecorder"

/**
 * The Play Store app if there is one, otherwise the same listing in the browser. The Play app is named outright:
 * a bare market:// link is claimed by the phone maker's own store on many phones (Realme, Oppo, Xiaomi), and
 * the free edition is only on Google Play.
 */
private fun openPlayEdition(context: Context) {
    val market = Intent(Intent.ACTION_VIEW, "market://details?id=$PLAY_PACKAGE".toUri())
        .setPackage("com.android.vending")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(market)
    } catch (e: ActivityNotFoundException) {
        val web = Intent(Intent.ACTION_VIEW, "https://play.google.com/store/apps/details?id=$PLAY_PACKAGE".toUri())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(web) }
    }
}
