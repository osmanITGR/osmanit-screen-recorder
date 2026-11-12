package com.osmanit.screenrecorder.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.osmanit.screenrecorder.R
import com.osmanit.screenrecorder.licence.Licence
import com.osmanit.screenrecorder.licence.LicencePurchase
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.osmanit.screenrecorder.recording.CallAudioTrial
import com.osmanit.screenrecorder.theme.Gold
import com.osmanit.screenrecorder.theme.GoldContainer
import com.osmanit.screenrecorder.util.OsmanIT
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import java.util.TimeZone

/**
 * Where the user buys or renews call audio, or types a code they were given. Hidden entirely when this build
 * carries no licence secret, so a build made without one behaves as it always did.
 */
@Composable
fun LicenceSection() {
    val context = LocalContext.current
    if (!remember { Licence.isEnforced(context) }) return

    var status by remember { mutableStateOf(Licence.status(context)) }
    var dialogOpen by remember { mutableStateOf(false) }
    // Bought from the home screen meanwhile? Then this row says so when Settings comes back into view
    LifecycleResumeEffect(Unit) {
        status = Licence.status(context)
        onPauseOrDispose { }
    }

    val (title, hint) = when (val s = status) {
        Licence.Status.Lifetime ->
            stringResource(R.string.licence_unlocked_title) to stringResource(R.string.licence_unlocked_hint)
        is Licence.Status.Active ->
            stringResource(R.string.licence_active_title) to stringResource(R.string.licence_active_hint, dayText(s.lastDay))
        is Licence.Status.Expired ->
            stringResource(R.string.licence_expired_title) to stringResource(R.string.licence_expired_hint, dayText(s.lastDay))
        Licence.Status.Locked ->
            stringResource(R.string.licence_locked_title) to stringResource(R.string.licence_locked_hint, CallAudioTrial.TRIAL_MINUTES)
    }
    val open = status is Licence.Status.Lifetime || status is Licence.Status.Active

    ListItem(
        colors = clearListItemColors(),
        headlineContent = { Text(title) },
        supportingContent = { Text(hint, color = MaterialTheme.colorScheme.onSurfaceVariant) },
        leadingContent = {
            Icon(
                imageVector = if (open) Icons.Rounded.Verified else Icons.Rounded.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        // A running plan can still be extended; only lifetime has nothing left to buy
        modifier = Modifier.clickable(enabled = status != Licence.Status.Lifetime) { dialogOpen = true },
    )

    if (!dialogOpen) return
    BuyDialog(
        status = status,
        onDismiss = { dialogOpen = false },
        onUnlocked = {
            status = Licence.status(context)
            dialogOpen = false
        },
    )
}

/**
 * The home screen's way in: a card that can't be missed while call audio is locked, has run out, or runs out
 * within a few days. Out of the way once there is nothing to buy (lifetime, or a plan with time to spare).
 */
@Composable
fun LicenceHomeCard() {
    val context = LocalContext.current
    if (!remember { Licence.isEnforced(context) }) return

    var status by remember { mutableStateOf(Licence.status(context)) }
    var dialogOpen by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        status = Licence.status(context)
        onPauseOrDispose { }
    }

    val today = remember(status) { Math.floorDiv(System.currentTimeMillis(), 24L * 60 * 60 * 1000) }
    val (title, body, action) = when (val s = status) {
        Licence.Status.Lifetime -> return
        is Licence.Status.Active -> {
            if (s.lastDay - today > ENDING_SOON_DAYS) return
            Triple(
                stringResource(R.string.licence_home_title_ending),
                stringResource(R.string.licence_home_body_ending, dayText(s.lastDay)),
                stringResource(R.string.licence_home_action_renew),
            )
        }
        is Licence.Status.Expired -> Triple(
            stringResource(R.string.licence_home_title_expired),
            stringResource(R.string.licence_home_body_expired, dayText(s.lastDay)),
            stringResource(R.string.licence_home_action_renew),
        )
        Licence.Status.Locked -> Triple(
            stringResource(R.string.licence_home_title_locked),
            stringResource(R.string.licence_home_body_locked, CallAudioTrial.TRIAL_MINUTES),
            stringResource(R.string.licence_home_action_buy),
        )
    }

    PremiumCard(modifier = Modifier.fillMaxWidth(), onClick = { dialogOpen = true }) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = CircleShape, color = GoldContainer, modifier = Modifier.size(40.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.PhoneInTalk,
                        contentDescription = null,
                        tint = Gold,
                        modifier = Modifier.padding(9.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        stringResource(R.string.licence_home_price),
                        style = MaterialTheme.typography.labelLarge,
                        color = Gold,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = { dialogOpen = true },
                colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color(0xFF2A1E00)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(action, fontWeight = FontWeight.Bold)
            }
            Text(
                stringResource(R.string.licence_home_methods),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
        }
    }
    Spacer(Modifier.height(16.dp))

    if (dialogOpen) {
        BuyDialog(
            status = status,
            onDismiss = { dialogOpen = false },
            onUnlocked = {
                status = Licence.status(context)
                dialogOpen = false
            },
        )
    }
}

/** A running plan starts showing the home card again this many days before it ends. */
private const val ENDING_SOON_DAYS = 5

@Composable
private fun BuyDialog(status: Licence.Status, onDismiss: () -> Unit, onUnlocked: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val deviceId = remember { Licence.deviceId(context) }
    val canBuy = remember { LicencePurchase.isAvailable(context) }
    // A payment entered earlier that never became a code: picked up again so nobody pays twice
    val pending = remember { LicencePurchase.pendingPayment(context) }

    var offer by remember { mutableStateOf<LicencePurchase.Offer?>(null) }
    var offerFailed by remember { mutableStateOf(false) }
    var planId by remember { mutableStateOf<String?>(null) }
    var methodId by remember { mutableStateOf<String?>(null) }
    var sender by remember { mutableStateOf(pending?.sender.orEmpty()) }
    var trx by remember { mutableStateOf(pending?.trx.orEmpty()) }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<Pair<String, Boolean>?>(null) } // text, and whether it is an error
    var manual by remember { mutableStateOf(!canBuy) }
    var code by remember { mutableStateOf("") }
    var codeError by remember { mutableStateOf<Int?>(null) } // a string resource

    fun finish() {
        // Whichever way it unlocked (a payment here, or a code from WhatsApp), nothing is waiting any more
        LicencePurchase.forgetPending(context)
        Toast.makeText(context, R.string.licence_unlocked_toast, Toast.LENGTH_LONG).show()
        onUnlocked()
    }

    fun verify() {
        val method = methodId ?: return
        busy = true
        note = null
        // Saved before the first question to the server, so closing the app mid-check loses nothing
        LicencePurchase.rememberPending(context, LicencePurchase.PendingPayment(method, sender, trx))
        scope.launch {
            // The payment SMS can take a minute or two to reach the server, so a "not yet" is asked again
            repeat(PENDING_TRIES) {
                when (val result = withContext(Dispatchers.IO) { LicencePurchase.claim(context, method, sender, trx) }) {
                    is LicencePurchase.Result.Unlocked -> {
                        busy = false
                        if (Licence.unlock(context, result.code) == Licence.UnlockResult.UNLOCKED) {
                            LicencePurchase.forgetPending(context)
                            // The server's words matter here: they say if this looked like a second payment
                            if (result.message.isNotBlank()) Toast.makeText(context, result.message, Toast.LENGTH_LONG).show()
                            finish()
                        } else {
                            note = context.getString(R.string.licence_code_wrong) to true
                        }
                        return@launch
                    }
                    is LicencePurchase.Result.Failed -> {
                        busy = false
                        note = (result.message ?: context.getString(R.string.licence_network_error)) to true
                        return@launch
                    }
                    is LicencePurchase.Result.Pending -> {
                        note = result.message to false
                        delay(PENDING_DELAY_MS)
                    }
                }
            }
            busy = false
            note = context.getString(R.string.licence_pending_gave_up) to true
        }
    }

    if (canBuy) {
        LaunchedEffect(Unit) {
            val loaded = withContext(Dispatchers.IO) { LicencePurchase.loadOffer(context) }
            offer = loaded
            offerFailed = loaded == null
            planId = loaded?.plans?.firstOrNull()?.id
            methodId = loaded?.methods?.let { methods ->
                (methods.firstOrNull { it.id == pending?.method } ?: methods.firstOrNull())?.id
            }
            // Carry on checking the earlier payment straight away, before the user thinks of paying again
            if (loaded != null && pending != null) verify()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.licence_buy_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.licence_buy_body, CallAudioTrial.TRIAL_MINUTES))

                // Anything that suggests this would be a second payment, said before the numbers are shown
                val warning = when {
                    pending != null -> stringResource(R.string.licence_pending_resume, pending.trx)
                    status is Licence.Status.Active -> stringResource(R.string.licence_already_active, dayText(status.lastDay))
                    offer?.boughtRecently == true -> stringResource(R.string.licence_bought_recently)
                    else -> null
                }
                if (canBuy && warning != null) Warning(warning)

                if (canBuy) {
                    val current = offer
                    when {
                        current != null -> {
                            val plan = current.plans.firstOrNull { it.id == planId } ?: current.plans.first()
                            val method = current.methods.firstOrNull { it.id == methodId } ?: current.methods.first()

                            Heading(R.string.licence_step_plan)
                            current.plans.forEach { p ->
                                Choice(
                                    selected = p.id == plan.id,
                                    text = stringResource(R.string.licence_plan_row, p.label, p.price),
                                    enabled = !busy,
                                ) { planId = p.id }
                            }

                            Heading(R.string.licence_step_pay)
                            current.methods.forEach { m ->
                                Choice(
                                    selected = m.id == method.id,
                                    text = "${m.label} · ${m.action}",
                                    enabled = !busy,
                                ) { methodId = m.id }
                            }
                            PayBox(method, plan.price)

                            Heading(R.string.licence_step_details)
                            OutlinedTextField(
                                value = sender,
                                onValueChange = { sender = it.filter { c -> c.isDigit() || c == '+' }.take(14) },
                                label = { Text(stringResource(R.string.licence_sender_label)) },
                                placeholder = { Text("01XXXXXXXXX") },
                                singleLine = true,
                                enabled = !busy,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = trx,
                                onValueChange = { trx = it.uppercase().filter { c -> c.isLetterOrDigit() }.take(14) },
                                label = { Text(stringResource(R.string.licence_trx_label)) },
                                supportingText = { Text(stringResource(R.string.licence_trx_hint)) },
                                singleLine = true,
                                enabled = !busy,
                                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Button(
                                onClick = { verify() },
                                enabled = !busy && sender.length >= 11 && trx.length >= 6,
                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                            ) {
                                if (busy) {
                                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(10.dp))
                                    Text(stringResource(R.string.licence_verifying))
                                } else {
                                    Text(stringResource(R.string.licence_verify_action))
                                }
                            }
                            note?.let { (text, isError) ->
                                Text(
                                    text = text,
                                    color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(top = 8.dp),
                                )
                            }
                        }
                        offerFailed -> Text(
                            text = stringResource(R.string.licence_offer_failed),
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 12.dp),
                        )
                        else -> Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(12.dp))
                            Text(stringResource(R.string.licence_offer_loading))
                        }
                    }

                    TextButton(onClick = { manual = !manual }, modifier = Modifier.padding(top = 8.dp)) {
                        Text(stringResource(R.string.licence_have_code))
                    }
                }

                if (manual) {
                    OutlinedTextField(
                        value = code,
                        onValueChange = {
                            code = it
                            codeError = null
                        },
                        label = { Text(stringResource(R.string.licence_code_label)) },
                        singleLine = true,
                        isError = codeError != null,
                        supportingText = codeError?.let { { Text(stringResource(it)) } },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextButton(
                        enabled = code.isNotBlank(),
                        onClick = {
                            when (Licence.unlock(context, code)) {
                                Licence.UnlockResult.UNLOCKED -> finish()
                                Licence.UnlockResult.EXPIRED -> codeError = R.string.licence_code_expired
                                Licence.UnlockResult.WRONG -> codeError = R.string.licence_code_wrong
                            }
                        },
                    ) { Text(stringResource(R.string.licence_unlock_action)) }
                }

                // Support needs this to look up a sale or issue a replacement code by hand
                Spacer(Modifier.height(12.dp))
                Text(
                    text = deviceId,
                    style = MaterialTheme.typography.titleMedium,
                    fontFamily = FontFamily.Monospace,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { copy(context, deviceId, R.string.licence_device_id_copied) },
                )
                Text(
                    text = stringResource(R.string.licence_device_id_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        // Closing mid-check is safe: the payment is remembered and checked again next time this opens
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.licence_close)) }
        },
        dismissButton = {
            TextButton(onClick = { OsmanIT.whatsAppSupport(context) }) {
                Text(stringResource(R.string.licence_ask_action))
            }
        },
    )
}

@Composable
private fun Heading(@StringRes text: Int) {
    Text(
        text = stringResource(text),
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun Choice(selected: Boolean, text: String, enabled: Boolean, onSelect: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect),
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Spacer(Modifier.width(8.dp))
        Text(text, modifier = Modifier.padding(vertical = 8.dp))
    }
}

/** The number to pay and how much, with the number one tap from the clipboard. */
@Composable
private fun PayBox(method: LicencePurchase.Method, price: Int) {
    val context = LocalContext.current
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.licence_pay_instruction, method.label, method.action))
            Text(
                text = method.number,
                style = MaterialTheme.typography.headlineSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable { copy(context, method.number, R.string.licence_number_copied) },
            )
            Text(stringResource(R.string.licence_pay_amount, price), fontWeight = FontWeight.Bold)
            Text(
                text = stringResource(R.string.licence_pay_once),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Warning(text: String) {
    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
    ) {
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(12.dp))
    }
}

private const val PENDING_TRIES = 12
private const val PENDING_DELAY_MS = 15_000L

/** A day number (days since 1970-01-01 UTC) as a date in the phone's own style. */
private fun dayText(day: Long): String =
    DateFormat.getDateInstance(DateFormat.MEDIUM).apply { timeZone = TimeZone.getTimeZone("UTC") }
        .format(Date(day * 24L * 60 * 60 * 1000))

private fun copy(context: Context, text: String, @StringRes toast: Int) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText("text", text))
    Toast.makeText(context, toast, Toast.LENGTH_SHORT).show()
}
