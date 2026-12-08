package org.persiansms.app

import android.Manifest
import android.app.UiModeManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.Intents.Insert
import android.provider.Settings
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.persiansms.app.data.ThemeMode
import org.persiansms.app.data.AppLockMethod
import org.persiansms.app.data.updateLauncherLanguage
import org.persiansms.app.design.PersianTheme
import org.persiansms.app.diagnostics.DiagnosticComponent
import org.persiansms.app.diagnostics.DiagnosticKind
import org.persiansms.app.diagnostics.DiagnosticResult
import org.persiansms.app.diagnostics.DiagnosticStage
import org.persiansms.app.diagnostics.Diagnostics
import org.persiansms.app.feature.sms.SmsAction
import org.persiansms.app.feature.sms.SmsPermission
import org.persiansms.app.feature.sms.SmsRoute
import org.persiansms.app.feature.sms.SmsViewModel
import org.persiansms.app.feature.lock.AppLockSettingsScreen
import org.persiansms.app.feature.lock.AppLockViewModel
import org.persiansms.app.feature.lock.DeviceAppAuthenticator
import org.persiansms.app.feature.lock.DeviceAuthPurpose
import org.persiansms.app.feature.lock.LockedApp
import org.persiansms.app.sms.SmsServices
import org.persiansms.app.sms.SmsBackupMode

class MainActivity : AppCompatActivity() {
    private var initialAccessInProgress = false
    private val foregroundForUnlock = mutableStateOf(false)
    private val services by lazy { SmsServices.get(applicationContext) }
    private val appLock by viewModels<AppLockViewModel> {
        viewModelFactory { initializer { AppLockViewModel(services.appLock) } }
    }
    private val deviceAuth = DeviceAppAuthenticator(this) { verified, failed -> appLock.finishDevice(verified, failed) }
    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) {
                foregroundForUnlock.value = false
                appLock.screenOff()
                deviceAuth.cancel()
            }
        }
    }
    private val model by viewModels<AppViewModel> {
        viewModelFactory {
            initializer { AppViewModel(services.settings, services.wallpapers) }
        }
    }
    private val sms by viewModels<SmsViewModel> {
        viewModelFactory {
            initializer { SmsViewModel(SmsServices.get(applicationContext)) }
        }
    }
    private val role = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        sms.refreshAccess()
        Diagnostics.record(
            DiagnosticKind.PERMISSION_RESULT, DiagnosticComponent.ACCESS, stage = DiagnosticStage.ROLE,
            result = if (sms.state.value.access.held) DiagnosticResult.OK else DiagnosticResult.DENIED,
        )
        if (initialAccessInProgress) {
            requestInitialPermissions()
        } else if (!sms.state.value.access.held) {
            sms.alert(R.string.sms_role_denied)
        }
    }
    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.isNotEmpty()) Diagnostics.record(
            DiagnosticKind.PERMISSION_RESULT, DiagnosticComponent.ACCESS, stage = DiagnosticStage.PERMISSIONS,
            result = if (result.values.all { it }) DiagnosticResult.OK else DiagnosticResult.DENIED,
        )
        sms.refreshAccess()
        if (Manifest.permission.POST_NOTIFICATIONS in result) model.onAction(AppAction.NotificationPermissionRequested)
        if (initialAccessInProgress) {
            initialAccessInProgress = false
        } else if (result.values.any { !it }) {
            sms.alert(R.string.sms_permission_denied)
        }
    }
    private val newMessageContactPicker = registerContactPicker(forNewMessage = true)
    private val draftContactPicker = registerContactPicker(forNewMessage = false)
    private val exportSms = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        uri?.let { sms.onAction(SmsAction.ExportBackup(it, SmsBackupMode.All)) }
    }
    private val exportSpam = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        uri?.let { sms.onAction(SmsAction.ExportBackup(it, SmsBackupMode.Spam)) }
    }
    private val importSms = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { sms.onAction(SmsAction.ImportBackup(it)) }
    }
    private val exportTraining = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        uri?.let { sms.onAction(SmsAction.ExportBackup(it, SmsBackupMode.Training)) }
    }
    private val exportPalin = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let { sms.onAction(SmsAction.SaveLabeledSpam(it)) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        ContextCompat.registerReceiver(this, screenOffReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
        Diagnostics.record(DiagnosticKind.LIFECYCLE, DiagnosticComponent.APP, stage = DiagnosticStage.CREATE)
        initialAccessInProgress = savedInstanceState?.getBoolean(INITIAL_ACCESS_IN_PROGRESS) == true
        enableEdgeToEdge()
        if (savedInstanceState == null) sms.openIntent(intent)

        setContent {
            val state by model.state.collectAsStateWithLifecycle()
            val smsState by sms.state.collectAsStateWithLifecycle()
            val lockState by appLock.state.collectAsStateWithLifecycle()
            val appContent = rememberSaveableStateHolder()
            val lockMethod = lockState.settings?.method
            val foreground = foregroundForUnlock.value
            LaunchedEffect(lockState.locked, lockMethod, foreground) {
                if (foreground && appLock.shouldRequestAutomaticUnlock()) authenticate(DeviceAuthPurpose.Unlock)
            }
            SideEffect {
                if (lockMethod == AppLockMethod.Off && !lockState.settingsVisible) {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
            LaunchedEffect(state.settings.theme, state.loading) {
                if (!state.loading) applyLaunchTheme(state.settings.theme)
            }
            LaunchedEffect(state.language, state.loading) {
                if (!state.loading) withContext(Dispatchers.IO) {
                    updateLauncherLanguage(applicationContext, state.language)
                }
            }
            LaunchedEffect(state.settings.notifications, state.language, state.loading, lockMethod) {
                if (!state.loading && lockMethod != null) refreshNotifications()
            }
            val appearance = if (state.loading && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                state.settings.copy(theme = ThemeMode.System)
            } else state.settings
            PersianTheme(appearance) { dark ->
                val chromeDark = if (!lockState.locked && smsState.route is SmsRoute.Thread && !smsState.threadCustomizationOpen) {
                    smsState.threadPreferences.resolveStyle(state.settings.conversationStyle).theme.isDark(dark)
                } else dark
                LaunchedEffect(chromeDark) {
                    val bars = if (chromeDark) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(
                            android.graphics.Color.TRANSPARENT,
                            android.graphics.Color.BLACK,
                        )
                    }
                    enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
                }

                if (lockState.locked) {
                    LockedApp(lockState, { appLock.verifyPin(it, edit = false) }) { authenticate(DeviceAuthPurpose.Unlock) }
                } else appContent.SaveableStateProvider("palin") {
                    PalinApp(
                        state = state,
                        onAction = model::onAction,
                        smsState = smsState,
                        inboxPages = sms.conversations,
                        dailyInboxRequest = sms.dailyInboxRequest,
                        dailyInboxMessages = sms.dailyInboxMessages,
                        folderPickerPages = sms.folderPickerPages,
                        threadPages = sms.messages,
                        spamPages = sms.spamConversations,
                        spamThreadPages = sms.spamMessages,
                        spamScan = sms.spamScan,
                        adaptiveSpam = sms.adaptiveSpam,
                        onSmsAction = ::onSmsAction,
                        contacts = sms.contacts,
                        appLockSettings = { AppLockSettingsScreen(appLock, deviceAuth.available, ::authenticate) },
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        services.historyScanScheduler.windowStarted()
    }

    override fun onStop() {
        services.historyScanScheduler.windowStopped()
        super.onStop()
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        appLock.interact()
        services.historyScanScheduler.onUserInteraction()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_MOVE || event.actionMasked == MotionEvent.ACTION_UP) {
            services.historyScanScheduler.onUserInteraction()
        }
        return super.dispatchTouchEvent(event)
    }

    override fun onResume() {
        super.onResume()
        val screenOn = getSystemService(PowerManager::class.java).isInteractive
        appLock.onResume(screenOn)
        foregroundForUnlock.value = screenOn
        Diagnostics.record(DiagnosticKind.LIFECYCLE, DiagnosticComponent.APP, stage = DiagnosticStage.FOREGROUND)
        model.refreshLanguage()
        sms.setForeground(true)
        lifecycleScope.launch {
            try {
                services.classification.start(recoverOnly = true)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
            }
        }
    }

    override fun onPause() {
        foregroundForUnlock.value = false
        Diagnostics.record(DiagnosticKind.LIFECYCLE, DiagnosticComponent.APP, stage = DiagnosticStage.BACKGROUND)
        sms.setForeground(false)
        super.onPause()
    }

    override fun onDestroy() {
        unregisterReceiver(screenOffReceiver)
        deviceAuth.cancel()
        appLock.finishDevice(false)
        super.onDestroy()
    }

    private fun authenticate(purpose: DeviceAuthPurpose) {
        if (appLock.startDevice(purpose)) deviceAuth.authenticate()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(INITIAL_ACCESS_IN_PROGRESS, initialAccessInProgress)
        super.onSaveInstanceState(outState)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        sms.openIntent(intent)
    }

    private fun onSmsAction(action: SmsAction) {
        if (action is SmsAction.Search) services.historyScanScheduler.onUserInteraction()
        when (action) {
            is SmsAction.PickBackupDestination -> {
                openBackupPicker {
                    when (action.mode) {
                        SmsBackupMode.All -> exportSms.launch("PALIN-all.smsbackup")
                        SmsBackupMode.Spam -> exportSpam.launch("PALIN-spam.smsbackup")
                        SmsBackupMode.Training -> {
                            if (services.access.canReadContacts()) {
                                val time = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
                                exportTraining.launch("PALIN-training-dataset-$time.smsbackup.txt")
                            } else sms.refreshAccess()
                        }
                    }
                }
            }
            SmsAction.PickBackupSource -> openBackupPicker { importSms.launch(arrayOf("*/*")) }
            SmsAction.PickLabeledSpamDestination -> openBackupPicker { exportPalin.launch("palin-feedback.json") }
            SmsAction.RequestRole -> if (!requestSmsRole()) sms.refreshAccess()
            SmsAction.RequestInitialAccess -> {
                if (initialAccessInProgress) return
                initialAccessInProgress = true
                if (!requestSmsRole()) requestInitialPermissions()
            }
            SmsAction.OpenPermissionSettings -> openPermissionSettings()
            SmsAction.OpenNotificationSettings -> openNotificationSettings(services.notifications.systemSettings())
            SmsAction.OpenNotificationChannel ->
                openNotificationSettings(services.notifications.channelSettings(model.state.value.settings.notifications))
            is SmsAction.OpenContactPicker -> openContactPicker(action.forNewMessage)
            is SmsAction.DialThreadNumber -> openThreadAction(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", action.number, null)))
            is SmsAction.OpenThreadContact -> {
                val intent = action.lookupUri?.let { Intent(Intent.ACTION_VIEW, it) }
                    ?: Intent(Intent.ACTION_INSERT).setDataAndType(Contacts.CONTENT_URI, Contacts.CONTENT_TYPE)
                        .putExtra(Insert.PHONE, action.number)
                openThreadAction(intent)
            }
            is SmsAction.RequestPermission -> {
                val needs = sms.permissions(action.permission)
                if (action.permission == SmsPermission.Notifications &&
                    (needs.isEmpty() || model.state.value.settings.notificationPermissionRequested &&
                        !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))
                ) {
                    openNotificationSettings(services.notifications.systemSettings())
                } else if (needs.isNotEmpty()) permissions.launch(needs) else sms.refreshAccess()
            }
            else -> sms.onAction(action)
        }
    }

    private fun applyLaunchTheme(theme: ThemeMode) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val mode = when (theme) {
                ThemeMode.System -> UiModeManager.MODE_NIGHT_AUTO
                ThemeMode.Light -> UiModeManager.MODE_NIGHT_NO
                ThemeMode.Dark, ThemeMode.Amoled -> UiModeManager.MODE_NIGHT_YES
            }
            getSystemService(UiModeManager::class.java)?.setApplicationNightMode(mode)
        } else {
            val mode = when (theme) {
                ThemeMode.System -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                ThemeMode.Light -> AppCompatDelegate.MODE_NIGHT_NO
                ThemeMode.Dark, ThemeMode.Amoled -> AppCompatDelegate.MODE_NIGHT_YES
            }
            delegate.localNightMode = mode
        }
    }

    private fun openBackupPicker(open: () -> Unit) {
        try {
            open()
        } catch (_: ActivityNotFoundException) {
            sms.alert(R.string.sms_backup_picker_error)
        }
    }

    private fun registerContactPicker(forNewMessage: Boolean) =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                val uri = result.data?.data
                if (uri != null) sms.onAction(SmsAction.PickRecipient(uri, forNewMessage))
                else sms.alert(R.string.sms_contact_pick_failed)
            }
        }

    private fun openContactPicker(forNewMessage: Boolean) {
        val picker = if (forNewMessage) newMessageContactPicker else draftContactPicker
        try {
            try {
                picker.launch(Intent(Intent.ACTION_PICK).setType(Phone.CONTENT_TYPE))
            } catch (_: ActivityNotFoundException) {
                picker.launch(Intent(Intent.ACTION_PICK, Phone.CONTENT_URI))
            }
        } catch (_: ActivityNotFoundException) {
            sms.alert(R.string.sms_contact_picker_unavailable)
        } catch (_: SecurityException) {
            sms.alert(R.string.sms_contact_picker_unavailable)
        }
    }

    private suspend fun refreshNotifications() {
        withContext(Dispatchers.IO) {
            try {
                services.notifications.reconcile(refresh = true)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                sms.alert(R.string.settings_read_error)
            }
        }
    }

    private fun openNotificationSettings(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            openPermissionSettings()
        }
    }

    private fun openThreadAction(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            sms.alert(R.string.sms_thread_action_error)
        } catch (_: SecurityException) {
            sms.alert(R.string.sms_thread_action_error)
        }
    }

    private fun requestSmsRole(): Boolean {
        val request = sms.roleRequest() ?: return false
        return try {
            role.launch(request)
            true
        } catch (_: ActivityNotFoundException) {
            sms.alert(R.string.sms_role_unavailable)
            false
        }
    }

    private fun requestInitialPermissions() {
        val needs = sms.permissions(
            SmsPermission.Messages, SmsPermission.Contacts, SmsPermission.Sim, SmsPermission.Notifications,
        )
        if (needs.isEmpty()) initialAccessInProgress = false else permissions.launch(needs)
    }

    private fun openPermissionSettings() {
        val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
        try {
            startActivity(details)
        } catch (_: ActivityNotFoundException) {
            sms.alert(R.string.sms_permission_settings_error)
        }
    }

    private companion object {
        const val INITIAL_ACCESS_IN_PROGRESS = "initial_access_in_progress"
    }
}
