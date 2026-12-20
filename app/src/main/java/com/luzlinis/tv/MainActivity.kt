package com.luzlinis.tv

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private var apps by mutableStateOf<List<AppEntry>>(emptyList())
    private var loaded by mutableStateOf(false)
    private var canales by mutableStateOf<List<Canal>>(emptyList())
    private var backgroundIndex by mutableIntStateOf(0)
    private var homeTick by mutableIntStateOf(0)
    private var resumeTick by mutableIntStateOf(0)
    private var inicioFijo by mutableStateOf(false)
    private var ventanaConFoco by mutableStateOf(true)

    private var ciudad by mutableStateOf(Ciudades.predeterminada())
    private var tiempo by mutableStateOf<Tiempo?>(null)
    private var tiempoEstado by mutableStateOf(TiempoEstado.CARGANDO)

    private val prefs by lazy { getSharedPreferences("luzlinis", Context.MODE_PRIVATE) }
    private val personalizar by lazy { PersonalizarApps(prefs) }

    // Se registra al crear la actividad: Android lo exige antes de que llegue a primer plano.
    private val selectorInicio = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        inicioFijo = Activacion.inicioFijo(this)
        resumeTick++
    }

    private val acciones by lazy {
        HomeAcciones(
            lanzarApp = { app -> launchApp(app) },
            siguienteFondo = { nextBackground() },
            abrirAjustes = { openSettings() },
            abrirCanal = { canal -> abrirCanal(canal) },
            abrirGemini = { abrirGemini() },
            elegirCiudad = { c -> elegirCiudad(c) },
            actualizarTiempo = { lifecycleScope.launch { cargarTiempo(forzar = true) } },
            pedirRolInicio = { pedirRolInicio() },
            abrirAccesibilidad = { abrirAccesibilidad() },
            abrirInicioOriginal = { abrirInicioOriginal() },
            abrirTienda = { abrirTienda() },
            abrirDownloader = { abrirDownloader() },
            buscarEnTienda = { nombre -> buscarEnTienda(nombre) },
            abrirInformacion = { app -> abrirInformacion(app) },
            desinstalar = { app -> desinstalar(app) },
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        backgroundIndex = prefs.getInt(KEY_BACKGROUND, 0).coerceIn(0, LuzBackgrounds.size - 1)
        ciudad = Ciudades.porId(prefs.getString(KEY_CIUDAD, null)) ?: Ciudades.predeterminada()
        canales = Canales.cargarLocal(this)
        inicioFijo = Activacion.inicioFijo(this)

        setContent {
            HomeScreen(
                apps = apps,
                loaded = loaded,
                canales = canales,
                wallpaper = LuzBackgrounds[backgroundIndex],
                homeTick = homeTick,
                resumeTick = resumeTick,
                tiempo = tiempo,
                tiempoEstado = tiempoEstado,
                ciudad = ciudad,
                inicioFijo = inicioFijo,
                ventanaConFoco = ventanaConFoco,
                personalizar = personalizar,
                acciones = acciones,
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
                } catch (e: CancellationException) {
                    throw e // el launcher salió de primer plano: se cancela sin avisar
                } catch (e: Exception) {
                    toast("No se pudieron leer las aplicaciones: ${e.javaClass.simpleName}")
                }
                loaded = true
            }
        }

        // El tiempo: se descarga al abrir (si lo guardado tiene más de 20 minutos) y luego cada 30.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    cargarTiempo(forzar = false)
                    delay(30 * 60_000L)
                }
            }
        }

        // La lista de canales: se mira si hay una más nueva en el repositorio (como mucho una vez por hora).
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                val cambio = withContext(Dispatchers.IO) { Canales.refrescarRemoto(applicationContext) }
                if (cambio) canales = Canales.cargarLocal(this@MainActivity)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Si llegamos aquí, el último intento de «Mantener inicio» funcionó.
        Activacion.alReanudarLauncher(this)
        inicioFijo = Activacion.inicioFijo(this)
        resumeTick++
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Cuando un panel, otra app o el aviso del sistema están delante, el inicio no debe tocar el foco.
        ventanaConFoco = hasFocus
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Pulsar Inicio estando ya en el launcher: volver arriba.
        if (intent.hasCategory(Intent.CATEGORY_HOME)) homeTick++
    }

    // ------------------------------------------------------------------ el tiempo

    private suspend fun cargarTiempo(forzar: Boolean) {
        val c = ciudad
        val ahora = System.currentTimeMillis()

        // Lo último guardado se enseña enseguida, mientras llega lo nuevo.
        if (tiempo?.ciudad != c.nombre) {
            val guardado = Weather.leerCache(prefs, c, 6 * 60 * 60_000L)
            if (guardado != null) {
                tiempo = guardado
                tiempoEstado = TiempoEstado.LISTO
            }
        }
        val actual = tiempo
        if (!forzar && actual != null && actual.ciudad == c.nombre && ahora - actual.actualizado < 20 * 60_000L) return

        if (tiempo == null) tiempoEstado = TiempoEstado.CARGANDO
        val json = withContext(Dispatchers.IO) { Weather.descargarJson(c) }
        val nuevo = if (json != null) Weather.parsear(json, c, System.currentTimeMillis()) else null
        if (json != null && nuevo != null) {
            Weather.guardar(prefs, c, json, nuevo.actualizado)
            if (c.id == ciudad.id) {
                tiempo = nuevo
                tiempoEstado = TiempoEstado.LISTO
            }
        } else if (tiempo == null) {
            tiempoEstado = TiempoEstado.ERROR
        }
    }

    private fun elegirCiudad(c: Ciudad) {
        if (c.id == ciudad.id) return
        ciudad = c
        prefs.edit().putString(KEY_CIUDAD, c.id).apply()
        tiempo = null
        tiempoEstado = TiempoEstado.CARGANDO
        lifecycleScope.launch { cargarTiempo(forzar = true) }
    }

    // ------------------------------------------------------------------ apps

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

    private fun abrirInformacion(app: AppEntry) {
        if (!AccionesApps.abrirInformacion(this, app.component.packageName)) toast("No se pudo abrir la información de ${app.label}")
    }

    private fun desinstalar(app: AppEntry) {
        if (!AccionesApps.desinstalar(this, app.component.packageName)) toast("No se pudo desinstalar ${app.label}")
    }

    private fun abrirTienda() {
        if (!AccionesApps.abrirTienda(this)) {
            toast("Esta TV no tiene tienda de apps. Prueba con «Instalar con Downloader».")
        }
    }

    private fun abrirDownloader() {
        if (!AccionesApps.abrirDownloader(this)) toast("No se pudo abrir Downloader")
    }

    private fun buscarEnTienda(nombre: String) {
        if (!AccionesApps.buscarEnTienda(this, nombre)) toast("No se pudo abrir la tienda de apps")
    }

    // ------------------------------------------------------------------ canales y Gemini

    private fun abrirCanal(canal: Canal) {
        try {
            startActivity(Intent(this, PlayerActivity::class.java).putExtra(PlayerActivity.EXTRA_CANAL, canal.id))
        } catch (e: Exception) {
            toast("No se pudo abrir ${canal.nombre}")
        }
    }

    /** Abre Gemini si está instalado; si no, el asistente de voz de la TV. */
    private fun abrirGemini() {
        val pm = packageManager
        val directo = pm.getLeanbackLaunchIntentForPackage(GEMINI) ?: pm.getLaunchIntentForPackage(GEMINI)
        val candidatos = listOfNotNull(
            directo,
            Intent(Intent.ACTION_ASSIST),
            Intent("android.intent.action.VOICE_ASSIST"),
            Intent(Intent.ACTION_VOICE_COMMAND),
        )
        for (intento in candidatos) {
            try {
                startActivity(intento.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (e: Exception) {
                // se prueba con el siguiente
            }
        }
        toast("Pulsa el botón del micrófono de tu mando para hablar con Gemini")
    }

    // ------------------------------------------------------------------ inicio fijo

    private fun pedirRolInicio() {
        when (Activacion.pedirRolInicio(this, selectorInicio)) {
            Activacion.Resultado.YA -> toast("LUZLINIS ya es el inicio de esta TV")
            Activacion.Resultado.AJUSTES -> toast("Elige LUZLINIS en la lista de pantallas de inicio")
            Activacion.Resultado.NINGUNO ->
                toast("Esta TV no deja elegir el inicio desde aquí. Prueba con «Mantener inicio».")
            Activacion.Resultado.PEDIDO -> Unit
        }
    }

    private fun abrirAccesibilidad() {
        if (Activacion.abrirAjustesAccesibilidad(this)) {
            Toast.makeText(this, "Busca «Mantener LUZLINIS como inicio» y actívalo", Toast.LENGTH_LONG).show()
        } else {
            toast("No se pudo abrir Accesibilidad")
        }
    }

    private fun abrirInicioOriginal() {
        if (!Activacion.abrirInicioOriginal(this)) toast("No encontré el inicio original de la TV")
    }

    // ------------------------------------------------------------------ varios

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
        const val KEY_CIUDAD = "ciudad"
        const val GEMINI = "com.google.android.apps.bard"
    }
}
