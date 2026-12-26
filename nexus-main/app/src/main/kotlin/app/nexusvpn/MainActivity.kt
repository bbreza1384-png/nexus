package app.nexusvpn

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import app.nexusvpn.design.NexusTheme
import app.nexusvpn.engine.SettingsStore
import app.nexusvpn.ui.Appearance
import app.nexusvpn.ui.NexusRoot
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        val persian = SettingsStore(newBase).load().persian
        val config = Configuration(newBase.resources.configuration)
        val locale = Locale(if (persian) "fa" else "en")
        config.setLocale(locale)
        config.setLayoutDirection(locale)
        super.attachBaseContext(newBase.createConfigurationContext(config))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Appearance.dark = SettingsStore(this).load().darkMode
        setContent {
            val dark = Appearance.dark
            LaunchedEffect(dark) {
                val style = if (dark) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            NexusTheme(darkTheme = dark) { NexusRoot() }
        }
    }
}
