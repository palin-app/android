package org.persiansms.app.feature.lock

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import org.persiansms.app.R
import org.persiansms.app.data.AppLockMethod
import org.persiansms.app.data.AppLockTimeout
import org.persiansms.app.design.AppPanel
import org.persiansms.app.design.BrandIcon
import org.persiansms.app.design.InlineLoadingProgress
import org.persiansms.app.design.Space
import org.persiansms.app.design.TonalIcon
import org.persiansms.app.feature.settings.SettingsChoice
import org.persiansms.app.feature.sms.localizedNumber

@Composable
internal fun LockedApp(
    state: AppLockState,
    verify: (String) -> Unit,
    authenticate: () -> Unit,
) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).verticalScroll(rememberScrollState())
                .padding(Space.large),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier.widthIn(max = 360.dp).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Space.medium),
            ) {
                BrandIcon(72.dp)
                Text(stringResource(R.string.app_lock_title), style = MaterialTheme.typography.headlineSmall)
                if (state.settings == null) {
                    if (state.loadingFailed) LockError(R.string.app_lock_error) else InlineLoadingProgress(true)
                } else {
                    Text(
                        stringResource(R.string.app_lock_unlock_note),
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    AppPanel {
                        Column(Modifier.fillMaxWidth().padding(Space.medium), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                            UnlockControls(state, verify, authenticate)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AppLockSettingsScreen(
    model: AppLockViewModel,
    deviceSecure: Boolean,
    authenticate: (DeviceAuthPurpose) -> Unit,
) {
    val state by model.state.collectAsStateWithLifecycle()
    val settings = state.settings ?: return
    DisposableEffect(model) {
        model.settingsVisible(true)
        onDispose { model.settingsVisible(false) }
    }
    var settingPin by remember { mutableStateOf(false) }
    LaunchedEffect(settings.method, state.editing) { settingPin = false }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.medium)) {
        AppPanel {
            Column(Modifier.fillMaxWidth().padding(Space.medium), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                TonalIcon(R.drawable.ic_lock)
                val status = when (settings.method) {
                    AppLockMethod.Off -> R.string.app_lock_off
                    AppLockMethod.Pin -> R.string.app_lock_pin
                    AppLockMethod.Device -> R.string.app_lock_device
                }
                Text(stringResource(status), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.app_lock_settings_note), color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (settings.method != AppLockMethod.Off && !state.editing) {
                    Text(stringResource(R.string.app_lock_edit_note), style = MaterialTheme.typography.bodyMedium)
                    UnlockControls(state, { model.verifyPin(it, edit = true) }) { authenticate(DeviceAuthPurpose.Edit) }
                } else {
                    Button(onClick = { settingPin = true }, enabled = !state.working, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(if (settings.method == AppLockMethod.Pin) R.string.app_lock_change_pin else R.string.app_lock_setup_pin))
                    }
                    if (settings.method != AppLockMethod.Device) {
                        TextButton(
                            onClick = { authenticate(DeviceAuthPurpose.Enable) },
                            enabled = deviceSecure && !state.working,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.app_lock_setup_device)) }
                        if (!deviceSecure) Text(stringResource(R.string.app_lock_device_required), style = MaterialTheme.typography.bodySmall)
                    }
                    if (settingPin) PinSetup(state.working) { pin ->
                        settingPin = false
                        model.changeMethod(AppLockMethod.Pin, pin)
                    }
                    state.error?.let { LockError(it) }
                }
            }
        }
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
            Text(stringResource(R.string.app_lock_timing), style = MaterialTheme.typography.titleMedium)
            for (timeout in AppLockTimeout.entries) {
                val label = when (timeout) {
                    AppLockTimeout.ScreenOff -> R.string.app_lock_screen_off
                    AppLockTimeout.FiveMinutes -> R.string.app_lock_five_minutes
                    AppLockTimeout.TenMinutes -> R.string.app_lock_ten_minutes
                }
                SettingsChoice(
                    label, selected = settings.timeout == timeout, leading = { TonalIcon(R.drawable.ic_lock) },
                    enabled = !state.working && (settings.method == AppLockMethod.Off || state.editing),
                ) { model.changeTimeout(timeout) }
            }
        }
        if (settings.method != AppLockMethod.Off && state.editing) {
            TextButton(
                onClick = { model.changeMethod(AppLockMethod.Off) }, enabled = !state.working,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.app_lock_disable), color = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
private fun UnlockControls(state: AppLockState, verify: (String) -> Unit, authenticate: () -> Unit) {
    val pin = remember { TextFieldState() }
    var remaining by remember(state.retrySeconds, state.working) { mutableIntStateOf(state.retrySeconds) }
    LaunchedEffect(state.retrySeconds, state.working) {
        while (remaining > 0) {
            delay(1000)
            remaining--
        }
    }
    if (state.settings?.method == AppLockMethod.Pin) {
        val enabled = !state.working && remaining == 0
        val canSubmit = enabled && pin.text.length in 6..12
        val submit = {
            if (canSubmit) {
                verify(pin.text.toString())
                pin.clearText()
            }
        }
        PinField(pin, R.string.app_lock_pin, enabled, submit)
        Button(onClick = submit, modifier = Modifier.fillMaxWidth(), enabled = canSubmit) {
            Text(stringResource(R.string.app_lock_verify))
        }
        if (remaining > 0) Text(
            stringResource(R.string.app_lock_retry, localizedNumber(remaining)),
            color = MaterialTheme.colorScheme.error,
        )
    } else {
        Button(onClick = authenticate, modifier = Modifier.fillMaxWidth(), enabled = !state.working) {
            Text(stringResource(R.string.app_lock_use_device))
        }
    }
    state.error?.let { LockError(it) }
    if (state.working) InlineLoadingProgress(true)
}

@Composable
private fun PinSetup(working: Boolean, onSet: (String) -> Unit) {
    val pin = remember { TextFieldState() }
    val confirmation = remember { TextFieldState() }
    val matches = pin.text.contentEquals(confirmation.text)
    val canSubmit = !working && pin.text.length in 6..12 && matches
    val submit = {
        if (canSubmit) {
            onSet(pin.text.toString())
            pin.clearText()
            confirmation.clearText()
        }
    }
    Text(stringResource(R.string.app_lock_pin_note), style = MaterialTheme.typography.bodySmall)
    PinField(pin, R.string.app_lock_pin, !working)
    PinField(confirmation, R.string.app_lock_confirm_pin, !working, submit)
    if (confirmation.text.length >= 6 && !matches) LockError(R.string.app_lock_pin_mismatch)
    Button(onClick = submit, enabled = canSubmit, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.app_lock_save_pin))
    }
}

@Composable
private fun PinField(
    state: TextFieldState,
    label: Int,
    enabled: Boolean,
    submit: (() -> Unit)? = null,
) {
    OutlinedSecureTextField(
        state = state,
        inputTransformation = PinDigits,
        label = { Text(stringResource(label)) },
        modifier = Modifier.fillMaxWidth(),
        textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr),
        enabled = enabled,
        textObfuscationMode = TextObfuscationMode.Hidden,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.NumberPassword,
            autoCorrectEnabled = false,
            imeAction = if (submit != null) ImeAction.Done else ImeAction.Default,
        ),
        onKeyboardAction = { performDefault ->
            if (submit != null) submit() else performDefault()
        },
    )
}

private val PinDigits = InputTransformation {
    val input = asCharSequence()
    if (input.length > 12 || input.any { it.digitToIntOrNull() == null }) {
        revertAllChanges()
    } else {
        for (index in input.indices) {
            val digit = input[index].digitToInt().digitToChar()
            if (input[index] != digit) replace(index, index + 1, digit.toString())
        }
    }
}

@Composable
private fun LockError(label: Int) {
    Text(
        stringResource(label),
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyMedium,
    )
}
