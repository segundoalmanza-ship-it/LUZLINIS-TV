package com.luzlinis.tv

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private var apps by mutableStateOf<List<AppEntry>>(emptyList())
    private var loaded by mutableStateOf(false)
    private var backgroundIndex by mutableIntStateOf(0)
    private var homeTick by mutableIntStateOf(0)

    private val prefs by lazy { getSharedPreferences("luzlinis", Context.MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        backgroundIndex = prefs.getInt(KEY_BACKGROUND, 0).coerceIn(0, LuzBackgrounds.size - 1)

        setContent {
            HomeScreen(
                apps = apps,
                loaded = loaded,
                wallpaper = LuzBackgrounds[backgroundIndex],
                homeTick = homeTick,
                onLaunch = { app -> launchApp(app) },
                onNextBackground = { nextBackground() },
                onOpenSettings = { openSettings() },
            )
        }

        // La pantalla aparece al instante; la lista de apps se carga en segundo plano
        // cada vez que el launcher vuelve a primer plano (por ejemplo tras instalar algo).
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                try {
                    val fresh = withContext(Dispatchers.Default) {
                        AppLoader.load(packageManager, packageName)
                    }
                    if (fresh != apps) apps = fresh
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e // el launcher salió de primer plano: se cancela sin avisar
                } catch (e: Exception) {
                    toast("No se pudieron leer las aplicaciones: ${e.javaClass.simpleName}")
                }
                loaded = true
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Pulsar Inicio estando ya en el launcher: volver arriba.
        if (intent.hasCategory(Intent.CATEGORY_HOME)) homeTick++
    }

    private fun launchApp(app: AppEntry) {
        val category = if (app.leanback) Intent.CATEGORY_LEANBACK_LAUNCHER else Intent.CATEGORY_LAUNCHER
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(category)
            .setComponent(app.component)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        try {
            startActivity(intent)
        } catch (e: Exception) {
            toast("No se pudo abrir ${app.label}")
        }
    }

    private fun nextBackground() {
        backgroundIndex = (backgroundIndex + 1) % LuzBackgrounds.size
        prefs.edit().putInt(KEY_BACKGROUND, backgroundIndex).apply()
    }

    private fun openSettings() {
        try {
            startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            toast("No se pudo abrir Ajustes")
        }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private companion object {
        const val KEY_BACKGROUND = "background"
    }
}
