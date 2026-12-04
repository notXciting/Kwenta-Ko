package com.kwentako.app.ui.lock

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.kwentako.app.R
import com.kwentako.app.domain.logic.PinHasher
import kotlinx.coroutines.launch

/**
 * A big number pad showing [length] filled dots. It only reports key presses; the caller owns the
 * PIN and reads its current value inside [onDigit], so fast taps are never lost to a stale copy.
 */
@Composable
fun PinPad(length: Int, onDigit: (Char) -> Unit, onDelete: () -> Unit, extraKey: (@Composable () -> Unit)? = null, keySize: Dp = 76.dp) {
    val desc = stringResource(R.string.lock_digits_entered, length, PinHasher.PIN_LENGTH)
    val gap = keySize / 5
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(gap)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.semantics { contentDescription = desc }) {
            repeat(PinHasher.PIN_LENGTH) { i ->
                Box(
                    Modifier.size(20.dp).background(
                        if (i < length) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, CircleShape,
                    )
                )
            }
        }
        listOf("123", "456", "789").forEach { rowKeys ->
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) { rowKeys.forEach { d -> Key(d.toString(), keySize) { onDigit(d) } } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(keySize), contentAlignment = Alignment.Center) { extraKey?.invoke() }
            Key("0", keySize) { onDigit('0') }
            FilledTonalButton(onClick = onDelete, modifier = Modifier.size(keySize), shape = CircleShape) {
                Icon(Icons.AutoMirrored.Filled.Backspace, stringResource(R.string.lock_delete_digit))
            }
        }
    }
}

/** Holds a PIN being typed. [onDigit] returns the full PIN once it has [PinHasher.PIN_LENGTH] digits. */
class PinEntry {
    var value by mutableStateOf("")
        private set

    fun onDigit(d: Char): String? {
        if (value.length >= PinHasher.PIN_LENGTH) return null
        value += d
        return value.takeIf { it.length == PinHasher.PIN_LENGTH }
    }

    fun delete() { value = value.dropLast(1) }
    fun clear() { value = "" }
}

@Composable
private fun Key(label: String, size: Dp, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, modifier = Modifier.size(size), shape = CircleShape, contentPadding = PaddingValues(0.dp)) {
        Text(label, style = MaterialTheme.typography.headlineMedium)
    }
}

/**
 * Full-screen lock drawn over the app (the screens behind keep their state). Back sends the app to
 * the background instead of revealing anything.
 */
@Composable
fun LockScreen(
    businessName: String,
    biometricEnabled: Boolean,
    onPin: suspend (String) -> UnlockResult,
    onBiometric: () -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val pin = remember { PinEntry() }
    var message by remember { mutableStateOf<UnlockResult?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { if (biometricEnabled) onBiometric() }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
      BoxWithConstraints(Modifier.fillMaxSize().systemBarsPadding()) {
        // Keys shrink on short screens (small phones, large text) so the whole pad always fits;
        // the column also scrolls as a last resort.
        val keySize = ((maxHeight - 300.dp) / 4.8f).coerceIn(44.dp, 76.dp)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
        ) {
            Icon(Icons.Default.Lock, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(40.dp))
            Text(businessName.ifBlank { stringResource(R.string.app_name) }, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Text(stringResource(R.string.lock_enter_pin), style = MaterialTheme.typography.titleMedium)
            when (val m = message) {
                is UnlockResult.Wrong -> Text(pluralStringResource(R.plurals.lock_wrong_pin, m.attemptsLeft, m.attemptsLeft), color = MaterialTheme.colorScheme.error)
                is UnlockResult.Wait -> Text(pluralStringResource(R.plurals.lock_wait, m.seconds.toInt(), m.seconds), color = MaterialTheme.colorScheme.error)
                else -> Text(" ")
            }
            PinPad(
                length = pin.value.length,
                onDigit = { d ->
                    message = null
                    pin.onDigit(d)?.let { entered ->
                        scope.launch {
                            val result = onPin(entered)
                            pin.clear()
                            if (result !is UnlockResult.Unlocked) message = result
                        }
                    }
                },
                onDelete = pin::delete,
                extraKey = if (biometricEnabled) ({
                    FilledTonalButton(onClick = onBiometric, modifier = Modifier.size(keySize), shape = CircleShape, contentPadding = PaddingValues(0.dp)) {
                        Icon(Icons.Default.Fingerprint, stringResource(R.string.lock_use_fingerprint), modifier = Modifier.size(32.dp))
                    }
                }) else null,
                keySize = keySize,
            )
            if (biometricEnabled) Text(stringResource(R.string.lock_forgot_hint), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        }
      }
    }
}
