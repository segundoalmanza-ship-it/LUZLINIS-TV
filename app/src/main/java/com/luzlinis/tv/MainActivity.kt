package com.luzlinis.tv

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.util.Log
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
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
    private var hdmi by mutableStateOf<List<EntradaHdmi>>(emptyList())
    // Solo en el emulador: puertos inventados para las pruebas (ver EntradasHdmi.deTextoDePrueba).
    private var hdmiForzado = false
    private var fondo by mutableStateOf(FondoElegido.Predeterminado)
    private var oscurecido by mutableIntStateOf(1)
    private var tamanoInterfaz by mutableIntStateOf(TamanoInterfaz.NORMAL.ordinal)
    // La foto de fondo: «fotoGuardada» = hay una copia en la app; «foto» = ya está lista para dibujar (solo si es el fondo).
    private var fotoGuardada by mutableStateOf(false)
    private var foto by mutableStateOf<ImageBitmap?>(null)
    private var permisoFotos by mutableStateOf(false)
    private var homeTick by mutableIntStateOf(0)
    private var resumeTick by mutableIntStateOf(0)
    private var inicioFijo by mutableStateOf(false)
    private var ventanaConFoco by mutableStateOf(true)
    // Para el botón de Gemini: el último mando que pulsó una tecla y si, tras abrir el asistente, esta pantalla cedió el foco.
    private var ultimoMando = -1
    private var asistenteVisible = false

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

    private val lanzadorPermisoFotos = registerForActivityResult(ActivityResultContracts.RequestPermission()) { concedido ->
        permisoFotos = concedido || tienePermisoFotos()
        if (!permisoFotos) toast("Sin permiso no puedo ver tus fotos. Prueba «Buscar en archivos»")
    }

    private val lanzadorArchivos = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) usarFoto(uri)
    }

    private val acciones by lazy {
        HomeAcciones(
            lanzarApp = { app -> launchApp(app) },
            abrirAjustes = { openSettings() },
            abrirCanal = { canal -> abrirCanal(canal) },
            abrirHdmi = { entrada -> abrirHdmi(entrada) },
            abrirGemini = { abrirGemini() },
            elegirCiudad = { c -> elegirCiudad(c) },
            actualizarTiempo = { lifecycleScope.launch { cargarTiempo(forzar = true) } },
            pedirRolInicio = { pedirRolInicio() },
            abrirAccesibilidad = { abrirAccesibilidad() },
            abrirAjustesApp = { abrirAjustesDeLaApp() },
            abrirInicioOriginal = { abrirInicioOriginal() },
            abrirTienda = { abrirTienda() },
            abrirDownloader = { abrirDownloader() },
            buscarEnTienda = { nombre -> buscarEnTienda(nombre) },
            abrirInformacion = { app -> abrirInformacion(app) },
            desinstalar = { app -> desinstalar(app) },
            elegirTamano = { t -> elegirTamano(t) },
            elegirFondo = { f -> elegirFondo(f) },
            cambiarOscurecido = { cambiarOscurecido() },
            pedirPermisoFotos = { pedirPermisoFotos() },
            buscarFotoEnArchivos = { buscarFotoEnArchivos() },
            usarFoto = { uri -> usarFoto(uri) },
            quitarFoto = { quitarFoto() },
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Antes el fondo era solo un color (número guardado como «background»): se respeta si no hay uno nuevo.
        fondo = FondoElegido.deClave(prefs.getString(KEY_FONDO, null))
            ?: FondoElegido(TipoFondo.COLOR, prefs.getInt(KEY_BACKGROUND, 0).coerceIn(0, LuzBackgrounds.size - 1))
        oscurecido = prefs.getInt(KEY_OSCURECIDO, 1).coerceIn(0, NIVELES_OSCURECIDO.size - 1)
        tamanoInterfaz = leerTamano(prefs).ordinal
        fotoGuardada = Fotos.existe(this)
        permisoFotos = tienePermisoFotos()
        if (fondo.tipo == TipoFondo.FOTO) lifecycleScope.launch { cargarFoto() }
        ciudad = Ciudades.porId(prefs.getString(KEY_CIUDAD, null)) ?: Ciudades.predeterminada()
        canales = Canales.cargarLocal(this)
        inicioFijo = Activacion.inicioFijo(this)
        if (!usarHdmiDePrueba(intent)) hdmi = runCatching { EntradasHdmi.leer(this) }.getOrDefault(emptyList())

        setContent {
            val tamano = TamanoInterfaz.deIndice(tamanoInterfaz)
            PantallaAdaptada(tamano) {
                HomeScreen(
                    apps = apps,
                    loaded = loaded,
                    canales = canales,
                    hdmi = hdmi,
                    fondo = fondo,
                    foto = foto,
                    fotoGuardada = fotoGuardada,
                    oscurecido = oscurecido,
                    permisoFotos = permisoFotos,
                    homeTick = homeTick,
                    resumeTick = resumeTick,
                    tiempo = tiempo,
                    tiempoEstado = tiempoEstado,
                    ciudad = ciudad,
                    inicioFijo = inicioFijo,
                    ventanaConFoco = ventanaConFoco,
                    tamano = tamano,
                    personalizar = personalizar,
                    acciones = acciones,
                )
            }
        }

        // La pantalla aparece al instante; la lista de apps se carga en segundo plano
        // cada vez que el launcher vuelve a primer plano (por ejemplo tras instalar algo).
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                try {
                    val escala = escalaImagenPara(resources.displayMetrics.widthPixels, esDispositivoLigero(this@MainActivity))
                    val fresh = withContext(Dispatchers.Default) {
                        AppLoader.load(packageManager, packageName, escala)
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

        // Las entradas HDMI: se leen al volver a primer plano y se vigilan mientras el launcher se ve
        // (se enchufa o se apaga un aparato, la persona renombra una entrada…).
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                try {
                    EntradasHdmi.vigilar(applicationContext) { lista ->
                        if (!hdmiForzado && lista != hdmi) hdmi = lista
                    }
                } catch (e: CancellationException) {
                    throw e // el launcher salió de primer plano: se deja de vigilar sin avisar
                } catch (e: Exception) {
                    Log.w("LuzHdmi", "no se pudieron vigilar las entradas HDMI: ${e.javaClass.simpleName}")
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Si llegamos aquí, el último intento de «Mantener inicio» funcionó.
        Activacion.alReanudarLauncher(this)
        inicioFijo = Activacion.inicioFijo(this)
        permisoFotos = tienePermisoFotos()
        resumeTick++
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Cuando un panel, otra app o el aviso del sistema están delante, el inicio no debe tocar el foco.
        ventanaConFoco = hasFocus
        if (!hasFocus) asistenteVisible = true
    }

    override fun onPause() {
        super.onPause()
        asistenteVisible = true
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Pulsar Inicio estando ya en el launcher: volver arriba.
        if (intent.hasCategory(Intent.CATEGORY_HOME)) homeTick++
        usarHdmiDePrueba(intent)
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

    // ------------------------------------------------------------------ entradas HDMI

    private fun abrirHdmi(entrada: EntradaHdmi) {
        if (!EntradasHdmi.abrir(this, entrada)) {
            toast("No se pudo abrir ${entrada.nombre} desde aquí. Cámbialo con el botón de entradas de tu mando.")
        }
    }

    /** Solo en un emulador: si el arranque trae puertos inventados para la prueba, se enseñan esos. */
    private fun usarHdmiDePrueba(intent: Intent?): Boolean {
        val inventadas = EntradasHdmi.deTextoDePrueba(intent?.getStringExtra(EXTRA_HDMI_PRUEBA)) ?: return false
        hdmiForzado = true
        hdmi = inventadas
        return true
    }

    /**
     * Abre el asistente de voz de la TV (Gemini o el Asistente de Google). Se prueban varias formas, de la
     * más a la menos directa. Si ninguna responde, o si responde pero no se ve nada, sale un aviso que dice
     * qué hacer: el botón nunca se queda sin avisar.
     */
    private fun abrirGemini() {
        val pm = packageManager
        val directo = pm.getLeanbackLaunchIntentForPackage(GEMINI) ?: pm.getLaunchIntentForPackage(GEMINI)
        // El asistente de la TV necesita saber desde qué mando se pidió para oír el micrófono de ese mando.
        val asistente = Intent(Intent.ACTION_ASSIST)
        if (Build.VERSION.SDK_INT >= 24 && ultimoMando >= 0) asistente.putExtra(Intent.EXTRA_ASSIST_INPUT_DEVICE_ID, ultimoMando)
        val candidatos = listOfNotNull(
            directo?.let { "app Gemini" to it },
            "asistente" to asistente,
            "asistente de voz" to Intent("android.intent.action.VOICE_ASSIST"),
            "búsqueda por voz" to Intent(RecognizerIntent.ACTION_WEB_SEARCH),
            "órdenes de voz" to Intent(Intent.ACTION_VOICE_COMMAND),
        )
        asistenteVisible = false
        for ((nombre, intento) in candidatos) {
            try {
                startActivity(intento.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                Log.i(TAG_GEMINI, "se abrió: $nombre (mando=$ultimoMando)")
                avisarSiNoSeVe()
                return
            } catch (e: Exception) {
                Log.i(TAG_GEMINI, "no se pudo abrir: $nombre (${e.javaClass.simpleName})")
            }
        }
        Log.w(TAG_GEMINI, "ningún asistente respondió")
        Toast.makeText(this, "Esta TV no abre el asistente desde aquí. Pulsa el botón del micrófono de tu mando y habla.", Toast.LENGTH_LONG).show()
    }

    /** Si tras lanzar el asistente esta pantalla sigue con el foco, no se ha visto nada: se da la pista del mando. */
    private fun avisarSiNoSeVe() {
        lifecycleScope.launch {
            delay(2200)
            if (!asistenteVisible) {
                Log.w(TAG_GEMINI, "se lanzó el asistente pero no se ve nada")
                Toast.makeText(
                    this@MainActivity,
                    "Si no oyes al asistente, pulsa el botón del micrófono de tu mando y habla.",
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    // Guarda qué mando se está usando: el asistente de la TV lo necesita para saber de qué micrófono oír.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.deviceId >= 0) ultimoMando = event.deviceId
        return super.dispatchKeyEvent(event)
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
            Toast.makeText(
                this,
                "Entra en «Mantener LUZLINIS como inicio» y pulsa OK en «Habilitar». Si se apaga solo, mira los pasos de «Activar».",
                Toast.LENGTH_LONG,
            ).show()
        } else {
            toast("No se pudo abrir Accesibilidad")
        }
    }

    private fun abrirAjustesDeLaApp() {
        if (Activacion.abrirAjustesDeLaApp(this)) {
            Toast.makeText(
                this,
                "Si ves «Permitir ajustes restringidos» (a veces en el menú de los tres puntos o en «Más»), actívalo. Si tu TV no lo trae, mira la nota de abajo en la ayuda.",
                Toast.LENGTH_LONG,
            ).show()
        } else {
            toast("No se pudo abrir los ajustes de LUZLINIS")
        }
    }

    private fun abrirInicioOriginal() {
        if (!Activacion.abrirInicioOriginal(this)) toast("No encontré el inicio original de la TV")
    }

    // ------------------------------------------------------------------ fondo de pantalla

    private fun elegirFondo(f: FondoElegido) {
        fondo = f
        prefs.edit().putString(KEY_FONDO, f.clave).apply()
        if (f.tipo == TipoFondo.FOTO) {
            lifecycleScope.launch { cargarFoto() }
        } else {
            foto = null // la foto grande no se queda en memoria si no se usa
        }
    }

    private fun cambiarOscurecido() {
        oscurecido = (oscurecido + 1) % NIVELES_OSCURECIDO.size
        prefs.edit().putInt(KEY_OSCURECIDO, oscurecido).apply()
    }

    /** Como mucho, el ancho de lo que dibuja la TV (y 1080p en una TV con poca memoria). */
    private fun anchoMaximoFoto(): Int {
        if (esDispositivoLigero(this)) return 1920
        return resources.displayMetrics.widthPixels.coerceIn(1920, 3840)
    }

    private suspend fun cargarFoto() {
        val ancho = anchoMaximoFoto()
        val lista = withContext(Dispatchers.IO) { Fotos.cargar(applicationContext, ancho) }
        if (lista != null) {
            if (fondo.tipo == TipoFondo.FOTO) foto = lista.asImageBitmap()
        } else {
            foto = null
            fotoGuardada = false
            if (fondo.tipo == TipoFondo.FOTO) elegirFondo(FondoElegido.Predeterminado)
        }
    }

    private fun usarFoto(uri: Uri) {
        lifecycleScope.launch {
            val ancho = anchoMaximoFoto()
            val guardada = withContext(Dispatchers.IO) { Fotos.guardar(applicationContext, uri, ancho) }
            if (!guardada) {
                toast("No se pudo usar esa foto")
                return@launch
            }
            fotoGuardada = true
            elegirFondo(FondoElegido(TipoFondo.FOTO))
        }
    }

    private fun quitarFoto() {
        Fotos.quitar(applicationContext)
        fotoGuardada = false
        foto = null
        if (fondo.tipo == TipoFondo.FOTO) elegirFondo(FondoElegido.Predeterminado)
    }

    private fun permisoDeFotos(): String =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE

    private fun tienePermisoFotos(): Boolean =
        checkCallingOrSelfPermission(permisoDeFotos()) == PackageManager.PERMISSION_GRANTED

    private fun pedirPermisoFotos() {
        if (tienePermisoFotos()) {
            permisoFotos = true
            return
        }
        try {
            lanzadorPermisoFotos.launch(permisoDeFotos())
        } catch (e: Exception) {
            toast("No se pudo pedir el permiso para ver tus fotos")
        }
    }

    private fun buscarFotoEnArchivos() {
        try {
            lanzadorArchivos.launch(arrayOf("image/*"))
        } catch (e: ActivityNotFoundException) {
            toast("Esta TV no tiene explorador de archivos. Usa «Fotos de la TV o USB».")
        } catch (e: Exception) {
            toast("No se pudo abrir el explorador de archivos")
        }
    }

    // ------------------------------------------------------------------ varios

    private fun elegirTamano(t: TamanoInterfaz) {
        tamanoInterfaz = t.ordinal
        prefs.edit().putInt(KEY_TAMANO, t.ordinal).apply()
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
        const val KEY_FONDO = "fondo"
        const val KEY_OSCURECIDO = "oscurecido"
        const val KEY_CIUDAD = "ciudad"
        const val GEMINI = "com.google.android.apps.bard"
        const val TAG_GEMINI = "LuzGemini"
        const val EXTRA_HDMI_PRUEBA = "hdmi_prueba"
    }
}
