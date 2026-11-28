package org.persiansms.app

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import org.persiansms.app.data.SettingsRepository
import org.persiansms.app.design.PersianTheme
import org.persiansms.app.feature.protection.ProtectionViewModel
import org.persiansms.app.feature.sms.SmsAction
import org.persiansms.app.feature.sms.SmsViewModel
import org.persiansms.app.sms.SmsServices

class MainActivity : AppCompatActivity() {
    private val model by viewModels<AppViewModel> {
        viewModelFactory {
            initializer { AppViewModel(SettingsRepository(applicationContext)) }
        }
    }
    private val sms by viewModels<SmsViewModel> {
        viewModelFactory {
            initializer { SmsViewModel(SmsServices.get(applicationContext)) }
        }
    }
    private val protection by viewModels<ProtectionViewModel> {
        viewModelFactory {
            initializer { ProtectionViewModel(SmsServices.get(applicationContext).classification) }
        }
    }
    private val role = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        sms.refreshAccess()
        if (!sms.state.value.access.held) {
            sms.alert(R.string.sms_role_denied)
        }
    }
    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        sms.refreshAccess()
        if (result.values.any { !it }) sms.alert(R.string.sms_permission_denied)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) sms.openIntent(intent)

        setContent {
            val state by model.state.collectAsStateWithLifecycle()
            val smsState by sms.state.collectAsStateWithLifecycle()
            val protectionState by protection.state.collectAsStateWithLifecycle()
            PersianTheme(state.settings) { dark ->
                LaunchedEffect(dark) {
                    val bars = if (dark) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(
                            android.graphics.Color.TRANSPARENT,
                            android.graphics.Color.BLACK,
                        )
                    }
                    enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
                }

                PersianSmsApp(
                    state = state,
                    onAction = model::onAction,
                    smsState = smsState,
                    onSmsAction = ::onSmsAction,
                    contacts = sms.contacts,
                    protectionState = protectionState,
                    onProtectionAction = protection::onAction,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        model.refreshLanguage()
        sms.setForeground(true)
        protection.resumeInterruptedScan()
    }

    override fun onPause() {
        sms.setForeground(false)
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        sms.openIntent(intent)
    }

    private fun onSmsAction(action: SmsAction) {
        when (action) {
            SmsAction.RequestRole -> {
                val request = sms.roleRequest()
                if (request == null) {
                    sms.refreshAccess()
                    return
                }
                try {
                    role.launch(request)
                } catch (_: ActivityNotFoundException) {
                    sms.alert(R.string.sms_role_unavailable)
                }
            }
            is SmsAction.RequestPermission -> {
                val needs = sms.permissions(action.permission)
                if (needs.isNotEmpty()) permissions.launch(needs) else sms.refreshAccess()
            }
            else -> sms.onAction(action)
        }
    }
}
