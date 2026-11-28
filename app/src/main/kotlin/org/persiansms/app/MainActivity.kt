package org.persiansms.app

import android.os.Bundle
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import org.persiansms.app.data.SettingsRepository
import org.persiansms.app.design.PersianTheme

class MainActivity : ComponentActivity() {
    private val model by viewModels<AppViewModel> {
        viewModelFactory {
            initializer { AppViewModel(SettingsRepository(applicationContext)) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.layoutDirection = View.LAYOUT_DIRECTION_RTL
        enableEdgeToEdge()

        setContent {
            val state by model.state.collectAsStateWithLifecycle()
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

                PersianSmsApp(state = state, onAction = model::onAction)
            }
        }
    }
}
