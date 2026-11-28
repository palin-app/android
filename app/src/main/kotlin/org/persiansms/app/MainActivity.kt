package org.persiansms.app

import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import org.persiansms.app.data.SettingsRepository
import org.persiansms.app.design.PersianTheme

class MainActivity : AppCompatActivity() {
    private val model by viewModels<AppViewModel> {
        viewModelFactory {
            initializer { AppViewModel(SettingsRepository(applicationContext)) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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

    override fun onResume() {
        super.onResume()
        model.refreshLanguage()
    }
}
