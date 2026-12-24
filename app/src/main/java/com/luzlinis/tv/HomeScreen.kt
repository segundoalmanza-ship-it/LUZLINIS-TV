package com.luzlinis.tv

import android.net.Uri
import android.text.format.DateFormat
import android.util.Log
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Todo lo que el inicio puede pedirle a la app. Así HomeScreen no necesita conocer la actividad. */
internal class HomeAcciones(
    val lanzarApp: (AppEntry) -> Unit,
    val abrirAjustes: () -> Unit,
    val abrirCanal: (Canal) -> Unit,
    val abrirHdmi: (EntradaHdmi) -> Unit,
    val abrirGemini: () -> Unit,
    val elegirCiudad: (Ciudad) -> Unit,
    val actualizarTiempo: () -> Unit,
    val pedirRolInicio: () -> Unit,
    val abrirAccesibilidad: () -> Unit,
    val abrirAjustesAyudante: () -> Unit,
    val abrirInicioOriginal: () -> Unit,
    val abrirTienda: () -> Unit,
    val abrirDownloader: () -> Unit,
    val buscarEnTienda: (String) -> Unit,
    val abrirInformacion: (AppEntry) -> Unit,
    val desinstalar: (AppEntry) -> Unit,
    val elegirTamano: (TamanoInterfaz) -> Unit,
    val elegirFondo: (FondoElegido) -> Unit,
    val cambiarOscurecido: () -> Unit,
    val pedirPermisoFotos: () -> Unit,
    val buscarFotoEnArchivos: () -> Unit,
    val usarFoto: (Uri) -> Unit,
    val quitarFoto: () -> Unit,
)

internal enum class Panel { NINGUNO, TIEMPO, ACTIVAR, BLOQUEO, MIS_APPS, MANDO, FONDO, GALERIA, SUIZA, PANTALLA, ACTUALIZAR }

private const val HUECO = 14

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun HomeScreen(
    apps: List<AppEntry>,
    loaded: Boolean,
    canales: List<Canal>,
    hdmi: List<EntradaHdmi>,
    fondo: FondoElegido,
    foto: ImageBitmap?,
    fotoGuardada: Boolean,
    oscurecido: Int,
    permisoFotos: Boolean,
    tamano: TamanoInterfaz,
    homeTick: Int,
    resumeTick: Int,
    tiempo: Tiempo?,
    tiempoEstado: TiempoEstado,
    ciudad: Ciudad,
    inicioFijo: Boolean,
    ventanaConFoco: Boolean,
    personalizar: PersonalizarApps,
    acciones: HomeAcciones,
) {
    val contexto = LocalContext.current
    val ligero = remember { esDispositivoLigero(contexto) }
    val gridState = rememberLazyGridState()
    val foco = remember { GestorFoco() }
    val focoGemini = remember { FocusRequester() }
    var panel by remember { mutableStateOf(Panel.NINGUNO) }
    // Se pidió el permiso de fotos para abrir la galería: al concederse, se abre sola.
    var galeriaPendiente by remember { mutableStateOf(false) }
    var appElegida by remember { mutableStateOf<AppEntry?>(null) }
    // El menú de una app se abrió desde una tarjeta del inicio (y no desde la lista de «Mis apps»):
    // al cerrarlo, el foco vuelve a esa app, aunque haya cambiado de sitio o desaparecido.
    var menuDesdeTarjeta by remember { mutableStateOf(false) }

    // ¿Hay algo con el foco dentro del inicio? [0] = ahora mismo, [1] = ya lo hubo alguna vez.
    // Lo anota el propio inicio (ver el onFocusChanged de la raíz).
    val raizConFoco = remember { BooleanArray(2) }

    // Favoritas (en su orden) y el resto de apps visibles.
    val favoritasClaves = personalizar.favoritas
    val ocultas = personalizar.ocultas
    val porClave = remember(apps) { apps.associateBy { it.key } }
    val favoritasApps = remember(favoritasClaves, porClave) { favoritasClaves.mapNotNull { porClave[it] } }
    val resto = remember(apps, favoritasClaves, ocultas) {
        apps.filter { it.key !in ocultas && it.key !in favoritasClaves }
    }
    val hayApps = favoritasApps.isNotEmpty() || resto.isNotEmpty()
    // Todas las apps visibles en el orden de la pantalla: sirve para saber a dónde devolver el foco.
    val visibles = remember(favoritasApps, resto) { favoritasApps + resto }

    // Tamaños según el ancho de la pantalla: apps pequeñas, y más columnas cuanto más grande es la TV.
    val anchoPantalla = LocalPantalla.current.anchoDp
    val columnas = when {
        anchoPantalla >= 1200 -> 8
        anchoPantalla >= 840 -> 7
        else -> 5
    }
    val anchoApp = ((anchoPantalla - 104 - (columnas - 1) * HUECO) / columnas).coerceAtLeast(80).dp
    val anchoCanal = anchoApp * 1.55f
    val anchoHdmi = anchoApp * 1.5f

    // Latido suave compartido (halo del foco y punto de «en vivo»). En TV con poca memoria, quieto.
    val pulso: State<Float> = if (ligero) {
        remember { mutableStateOf(1f) }
    } else {
        rememberInfiniteTransition(label = "pulso").animateFloat(
            initialValue = 0.55f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1_400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "latido",
        )
    }

    // Aparición escalonada solo durante los primeros segundos.
    var intro by remember { mutableStateOf(!ligero) }
    LaunchedEffect(Unit) {
        delay(2_500)
        intro = false
    }

    // En una pantalla de inicio, «Atrás» no debe cerrarla.
    BackHandler { }

    // La persona dio permiso para ver sus fotos justo después de pedir la galería: se abre sola.
    LaunchedEffect(permisoFotos) {
        if (permisoFotos && galeriaPendiente) {
            galeriaPendiente = false
            panel = Panel.GALERIA
        }
    }

    // Sitio de una app dentro de la cuadrícula: Gemini, [rótulo y fila de canales], fila de HDMI,
    // [rótulo y favoritas], rótulo y apps.
    fun indiceEnCuadricula(clave: String): Int {
        var i = 1
        if (canales.isNotEmpty()) i += 2
        i += 1 // la fila de las entradas HDMI (o el aviso de que la TV no tiene ninguna)
        if (favoritasApps.isNotEmpty()) {
            i += 1
            val enFavoritas = favoritasApps.indexOfFirst { it.key == clave }
            if (enFavoritas >= 0) return i + enFavoritas
            i += favoritasApps.size
        }
        i += 1
        val enResto = resto.indexOfFirst { it.key == clave }
        return if (enResto >= 0) i + enResto else -1
    }

    // Devuelve el foco a donde estaba: a la misma app si sigue visible; si no, a la que ocupa su sitio; si no, a la primera.
    val restaurar: suspend (String) -> Unit = restaurando@{ motivo ->
        val clave = foco.ultimaClave
        val destino: String? = when {
            visibles.isEmpty() -> null
            clave != null && visibles.any { it.key == clave } -> clave
            else -> visibles[foco.ultimaPosicion.coerceIn(0, visibles.size - 1)].key
        }
        Log.i("LuzMando", "foco-restaurado motivo=$motivo destino=${destino ?: "ninguno"}")
        if (destino == null) {
            if (loaded) runCatching { focoGemini.requestFocus() }
            return@restaurando
        }
        if (foco.pedir(destino)) return@restaurando
        // La tarjeta no está dibujada (está fuera de pantalla): se acerca y se vuelve a pedir.
        val indice = indiceEnCuadricula(destino)
        if (indice >= 0) gridState.scrollToItem(indice)
        repeat(3) {
            withFrameNanos { }
            if (foco.pedir(destino)) return@restaurando
        }
    }
    val restaurarActual = rememberUpdatedState(restaurar)
    val ventanaActual = rememberUpdatedState(ventanaConFoco)

    // Foco inicial: la primera app. Si no cabe en pantalla todavía, el banner de arriba.
    LaunchedEffect(hayApps) {
        if (hayApps) {
            val primera = visibles.first().key
            repeat(4) { intento ->
                withFrameNanos { }
                if (foco.pedir(primera)) {
                    Log.i("LuzMando", "foco-inicial intento=${intento + 1}")
                    return@LaunchedEffect
                }
                delay(100)
            }
            runCatching { focoGemini.requestFocus() }
        }
    }

    // Al abrir el launcher, antes de la primera pulsación, la pantalla se queda arriba (Gemini y canales a la vista).
    // Con la fila de entradas HDMI no siempre cabe todo en pantalla, y colocar el foco o las tarjetas no debe dejarla
    // desplazada hacia abajo. Solo vale en los primeros segundos (20 como mucho) y mientras no se pulse nada (por si alguien usa un ratón).
    LaunchedEffect(gridState) {
        val inicio = System.nanoTime()
        var avisos = 0
        snapshotFlow { gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset }
            .collect { (indice, desfase) ->
                if (indice == 0 && desfase == 0) return@collect
                val segundos = (System.nanoTime() - inicio) / 1_000_000_000L
                if (avisos < 12) {
                    avisos++
                    val info = gridState.layoutInfo
                    Log.i(
                        "LuzMando",
                        "desplazamiento indice=$indice desfase=$desfase teclas=${foco.teclas} a_los=${segundos}s " +
                            "alto=${info.viewportSize.height} elementos=${info.totalItemsCount}",
                    )
                }
                if (foco.teclas == 0 && segundos < 20) gridState.scrollToItem(0)
            }
    }

    // Tras cambiar favoritas, ocultas o la lista de apps, la tarjeta que tenía el foco pudo cambiar de sitio
    // o desaparecer: el foco la sigue (o pasa a la vecina) en vez de saltar a otro lugar.
    LaunchedEffect(favoritasClaves, ocultas, apps) {
        withFrameNanos { }
        withFrameNanos { }
        if (raizConFoco[1] && !raizConFoco[0]) restaurarActual.value("cambio-de-lista")
    }

    // Al cerrar el menú de una app (por ejemplo tras «Añadir a favoritas» u «Ocultar»), su tarjeta cambia de sitio o
    // desaparece y Compose manda el foco a la primera de la pantalla (el botón del tiempo). Aquí se devuelve a la app,
    // o a la que ocupa su sitio, salvo que la persona ya haya pulsado otra tecla.
    LaunchedEffect(appElegida, ventanaConFoco) {
        if (appElegida == null && menuDesdeTarjeta && ventanaConFoco && panel == Panel.NINGUNO) {
            menuDesdeTarjeta = false
            val teclasAntes = foco.teclas
            withFrameNanos { }
            withFrameNanos { }
            if (foco.teclas != teclasAntes) return@LaunchedEffect
            restaurarActual.value("tras-menu")
            delay(300)
            if (foco.teclas != teclasAntes) return@LaunchedEffect
            restaurarActual.value("tras-menu")
        }
    }

    // Red de seguridad: si el foco se pierde por cualquier otro motivo, vuelve solo, sin esperar a que se pulse algo.
    // Solo actúa si el foco falta durante más de 0,4 s y como mucho 5 veces seguidas.
    LaunchedEffect(Unit) {
        var sinFoco = 0
        var intentos = 0
        while (true) {
            delay(200)
            val perdido = ventanaActual.value && raizConFoco[1] && !raizConFoco[0]
            if (!perdido) {
                sinFoco = 0
                intentos = 0
                continue
            }
            sinFoco++
            if (sinFoco >= 2 && intentos < 5) {
                sinFoco = 0
                intentos++
                restaurarActual.value("vigilante")
            }
        }
    }

    // Pulsar Inicio estando ya en el launcher: cerrar paneles, volver arriba y a la primera app.
    LaunchedEffect(homeTick) {
        if (homeTick > 0) {
            panel = Panel.NINGUNO
            appElegida = null
            gridState.scrollToItem(0)
            withFrameNanos { }
            visibles.firstOrNull()?.let { foco.pedir(it.key) }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onFocusChanged {
                raizConFoco[0] = it.hasFocus
                if (it.hasFocus) raizConFoco[1] = true
            }
            // Cuenta las teclas pulsadas (para no mover el foco de golpe si la persona ya se está moviendo).
            .onPreviewKeyEvent { evento ->
                if (evento.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) foco.teclas++
                false
            }
            // Menú (y teclas parecidas) fuera de una app: abre «Mis apps». Sobre una app abre el menú de esa app.
            .onKeyEvent { evento ->
                val tecla = evento.nativeKeyEvent
                if (Mando.esOpciones(tecla.keyCode)) {
                    if (tecla.action == KeyEvent.ACTION_DOWN && tecla.repeatCount == 0) {
                        Log.i("LuzMando", "opciones-generales tecla=${Mando.nombre(tecla.keyCode)}")
                        panel = Panel.MIS_APPS
                    }
                    true
                } else {
                    false
                }
            }
    ) {
        FondoPantalla(fondo = fondo, foto = foto, oscurecido = oscurecido, ligero = ligero)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 40.dp, vertical = 22.dp),
        ) {
            Header(
                nombreFondo = fondo.nombre,
                tiempo = tiempo,
                tiempoEstado = tiempoEstado,
                ciudad = ciudad,
                inicioFijo = inicioFijo,
                alTiempo = { panel = Panel.TIEMPO },
                alFondo = { panel = Panel.FONDO },
                alMisApps = { panel = Panel.MIS_APPS },
                alAjustes = acciones.abrirAjustes,
                alActivar = { panel = Panel.ACTIVAR },
                alActualizar = { panel = Panel.ACTUALIZAR },
            )
            Spacer(Modifier.height(8.dp))

            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(columnas),
                // Margen extra para que la tarjeta enfocada, al agrandarse, no se corte.
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(HUECO.dp),
                verticalArrangement = Arrangement.spacedBy(HUECO.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item(key = "gemini", span = { GridItemSpan(maxLineSpan) }) {
                    GeminiBanner(
                        entrada = rememberEntrada(0, intro),
                        onClick = acciones.abrirGemini,
                        modifier = Modifier.focusRequester(focoGemini),
                    )
                }

                if (canales.isNotEmpty()) {
                    item(key = "t-canales", span = { GridItemSpan(maxLineSpan) }) { Seccion("Canales en directo") }
                    item(key = "canales", span = { GridItemSpan(maxLineSpan) }) {
                        LazyRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp),
                        ) {
                            itemsIndexed(canales, key = { _, c -> c.id }) { i, canal ->
                                CanalTile(
                                    canal = canal,
                                    ancho = anchoCanal,
                                    entrada = rememberEntrada(i + 1, intro),
                                    pulso = pulso,
                                    onClick = { acciones.abrirCanal(canal) },
                                )
                            }
                        }
                    }
                }

                // Entradas HDMI: rótulo y una fila baja de tarjetas (una por puerto), para no alargar la pantalla principal.
                item(key = "hdmi", span = { GridItemSpan(maxLineSpan) }) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Seccion("Entradas HDMI")
                        if (hdmi.isEmpty()) {
                            BasicText(
                                text = "Esta TV no dice qué entradas HDMI tiene.",
                                style = TextStyle(color = LuzColors.TextSecondary, fontSize = 14.sp),
                                modifier = Modifier.padding(start = 6.dp, top = 10.dp, bottom = 10.dp),
                            )
                        } else {
                            LazyRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                            ) {
                                itemsIndexed(hdmi, key = { _, e -> e.id }) { i, entrada ->
                                    HdmiTile(
                                        entrada = entrada,
                                        ancho = anchoHdmi,
                                        animacion = rememberEntrada(i + 2, intro),
                                        pulso = pulso,
                                        onClick = { acciones.abrirHdmi(entrada) },
                                        // En los extremos de la fila el foco se queda donde está: sin esto, IZQUIERDA en el
                                        // primer puerto o DERECHA en el último saltaban a una app de la fila de abajo.
                                        modifier = Modifier.focusProperties {
                                            if (i == 0) left = FocusRequester.Cancel
                                            if (i == hdmi.lastIndex) right = FocusRequester.Cancel
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                if (favoritasApps.isNotEmpty()) {
                    item(key = "t-fav", span = { GridItemSpan(maxLineSpan) }) { Seccion("Favoritas") }
                    itemsIndexed(favoritasApps, key = { _, a -> "f-" + a.key }) { i, app ->
                        AppTile(
                            app = app,
                            entrada = rememberEntrada(i + 4, intro),
                            pulso = pulso,
                            peticion = foco.de(app.key),
                            favorita = true,
                            onClick = { acciones.lanzarApp(app) },
                            onMenu = {
                                menuDesdeTarjeta = true
                                appElegida = app
                            },
                            onEnfocar = {
                                foco.ultimaClave = app.key
                                foco.ultimaPosicion = i
                            },
                        )
                    }
                }

                item(key = "t-apps", span = { GridItemSpan(maxLineSpan) }) {
                    Seccion(if (favoritasApps.isEmpty()) "Aplicaciones" else "Otras aplicaciones")
                }
                itemsIndexed(resto, key = { _, a -> a.key }) { i, app ->
                    AppTile(
                        app = app,
                        entrada = rememberEntrada(i + 6, intro),
                        pulso = pulso,
                        peticion = foco.de(app.key),
                        favorita = false,
                        onClick = { acciones.lanzarApp(app) },
                        onMenu = {
                            menuDesdeTarjeta = true
                            appElegida = app
                        },
                        onEnfocar = {
                            foco.ultimaClave = app.key
                            foco.ultimaPosicion = favoritasApps.size + i
                        },
                    )
                }
                item(key = "mas") {
                    AccionTile(
                        emoji = "＋",
                        texto = "Añadir apps",
                        entrada = rememberEntrada(resto.size + 6, intro),
                        pulso = pulso,
                        onClick = acciones.abrirTienda,
                    )
                }
                item(key = "mando") {
                    AccionTile(
                        emoji = "🎮",
                        texto = "Probar mando",
                        entrada = rememberEntrada(resto.size + 7, intro),
                        pulso = pulso,
                        onClick = { panel = Panel.MANDO },
                    )
                }
                item(key = "pantalla") {
                    AccionTile(
                        emoji = "🖥️",
                        texto = "Pantalla",
                        entrada = rememberEntrada(resto.size + 8, intro),
                        pulso = pulso,
                        onClick = { panel = Panel.PANTALLA },
                    )
                }
                item(key = "actualizar") {
                    AccionTile(
                        emoji = "🔄",
                        texto = "Actualizar",
                        entrada = rememberEntrada(resto.size + 9, intro),
                        pulso = pulso,
                        onClick = { panel = Panel.ACTUALIZAR },
                    )
                }
                if (loaded && !hayApps) {
                    item(key = "vacio", span = { GridItemSpan(maxLineSpan) }) {
                        BasicText(
                            text = "No encontré aplicaciones instaladas.",
                            style = TextStyle(color = LuzColors.TextSecondary, fontSize = 18.sp),
                        )
                    }
                }
            }
        }

        when (panel) {
            Panel.TIEMPO -> PanelTiempo(
                estado = tiempoEstado,
                tiempo = tiempo,
                ciudad = ciudad,
                alElegirCiudad = acciones.elegirCiudad,
                alActualizar = acciones.actualizarTiempo,
                alCerrar = { panel = Panel.NINGUNO },
            )
            Panel.ACTIVAR -> PanelActivar(
                refresco = resumeTick,
                acciones = acciones,
                alAyuda = { panel = Panel.BLOQUEO },
                alCerrar = { panel = Panel.NINGUNO },
            )
            Panel.BLOQUEO -> PanelBloqueo(
                refresco = resumeTick,
                acciones = acciones,
                alCerrar = { panel = Panel.ACTIVAR },
            )
            Panel.MIS_APPS -> PanelMisApps(
                apps = apps,
                personalizar = personalizar,
                acciones = acciones,
                alElegirApp = {
                    menuDesdeTarjeta = false
                    appElegida = it
                },
                alCerrar = { panel = Panel.NINGUNO },
            )
            Panel.MANDO -> PanelProbarMando(alCerrar = { panel = Panel.NINGUNO })
            Panel.FONDO -> PanelFondo(
                fondo = fondo,
                fotoGuardada = fotoGuardada,
                oscurecido = oscurecido,
                acciones = acciones,
                alElegirFoto = {
                    if (permisoFotos) {
                        panel = Panel.GALERIA
                    } else {
                        galeriaPendiente = true
                        acciones.pedirPermisoFotos()
                    }
                },
                alSuiza = { panel = Panel.SUIZA },
                alCerrar = { panel = Panel.NINGUNO },
            )
            Panel.SUIZA -> PanelSuiza(
                fondo = fondo,
                oscurecido = oscurecido,
                acciones = acciones,
                alVolver = { panel = Panel.FONDO },
            )
            Panel.GALERIA -> PanelGaleria(
                alElegir = { uri ->
                    acciones.usarFoto(uri)
                    panel = Panel.FONDO
                },
                alAtras = { panel = Panel.FONDO },
            )
            Panel.PANTALLA -> PanelPantalla(
                tamano = tamano,
                alElegir = acciones.elegirTamano,
                alCerrar = { panel = Panel.NINGUNO },
            )
            Panel.ACTUALIZAR -> PanelActualizar(
                refresco = resumeTick,
                alCerrar = { panel = Panel.NINGUNO },
            )
            Panel.NINGUNO -> Unit
        }

        // El botón de Gemini no consiguió abrir ningún asistente: se dice qué hacer y qué se probó.
        val avisoAsistente = Asistente.aviso
        if (avisoAsistente != null) {
            PanelAsistente(
                lineas = avisoAsistente.lineas,
                alReintentar = {
                    Asistente.cerrarAviso()
                    acciones.abrirGemini()
                },
                alCerrar = { Asistente.cerrarAviso() },
            )
        }

        val elegida = appElegida
        if (elegida != null) {
            PanelOpcionesApp(
                app = elegida,
                personalizar = personalizar,
                acciones = acciones,
                alCerrar = { appElegida = null },
            )
        }
    }
}

@Composable
private fun Seccion(texto: String) {
    BasicText(
        text = texto.uppercase(),
        style = TextStyle(
            color = LuzColors.TextSecondary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 2.sp,
        ),
        modifier = Modifier.padding(start = 6.dp, top = 6.dp),
    )
}

/**
 * Barra de arriba: el título con la versión, los seis botones (tiempo, fondo, mis apps, ajustes, activar y actualizar)
 * y el reloj. Todo en una línea si cabe; si no (ciudad con nombre largo, «Inicio fijo ✓», tamaños de interfaz «Grande» y
 * «Muy grande»), los botones pasan a una segunda línea en vez de cortarse o apretar el título.
 */
@Composable
private fun Header(
    nombreFondo: String,
    tiempo: Tiempo?,
    tiempoEstado: TiempoEstado,
    ciudad: Ciudad,
    inicioFijo: Boolean,
    alTiempo: () -> Unit,
    alFondo: () -> Unit,
    alMisApps: () -> Unit,
    alAjustes: () -> Unit,
    alActivar: () -> Unit,
    alActualizar: () -> Unit,
) {
    val context = LocalContext.current
    val version = remember { Actualizador.versionParaMostrar(context) }
    val textoTiempo = when {
        tiempo != null -> Weather.emoji(tiempo.codigo, tiempo.esDia) + " " + tiempo.temperatura + "° " + ciudad.nombre
        tiempoEstado == TiempoEstado.CARGANDO -> "Tiempo…"
        else -> "Tiempo no disponible"
    }

    CabeceraAdaptable(
        titulo = { TituloLuz(version) },
        botones = {
            // Botones algo más estrechos que los de los paneles (denso). El del tiempo es el único que se acorta con «…»
            // (si la ciudad tiene un nombre muy largo); los demás tienen que verse enteros y, si no, la prueba lo anota.
            BotonLuz(textoTiempo, alTiempo, modifier = Modifier.widthIn(max = 150.dp), compacto = true, denso = true)
            BotonLuz("Fondo: $nombreFondo", alFondo, compacto = true, denso = true, avisarRecorte = true)
            BotonLuz("Mis apps", alMisApps, compacto = true, denso = true, avisarRecorte = true)
            BotonLuz("Ajustes", alAjustes, compacto = true, denso = true, avisarRecorte = true)
            BotonLuz(
                texto = if (inicioFijo) "Inicio fijo ✓" else "Activar",
                onClick = alActivar,
                compacto = true,
                denso = true,
                marcado = !inicioFijo,
                avisarRecorte = true,
            )
            BotonLuz("Actualizar", alActualizar, compacto = true, denso = true, avisarRecorte = true)
        },
        reloj = { Reloj() },
    )
}

/**
 * Coloca título, botones y reloj. Mide cada cosa con su ancho natural: si los tres caben en una línea, el título va a la
 * izquierda y los botones junto al reloj, a la derecha; si no caben, el título y el reloj quedan arriba y los botones debajo.
 * Los botones son los mismos en los dos casos (no se vuelven a crear), así que el foco del mando no se pierde al cambiar.
 */
@Composable
private fun CabeceraAdaptable(
    titulo: @Composable () -> Unit,
    botones: @Composable () -> Unit,
    reloj: @Composable () -> Unit,
) {
    Layout(
        content = {
            Box { titulo() }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) { botones() }
            Box { reloj() }
        },
        modifier = Modifier.fillMaxWidth(),
    ) { medibles, restricciones ->
        val ancho = restricciones.maxWidth
        val hueco = 14.dp.roundToPx()
        val sinLimite = Constraints()
        val pTitulo = medibles[0].measure(sinLimite)
        val pBotones = medibles[1].measure(sinLimite)
        val pReloj = medibles[2].measure(sinLimite)
        val enUnaLinea = pTitulo.width + hueco + pBotones.width + hueco + pReloj.width <= ancho
        if (enUnaLinea) {
            val alto = maxOf(pTitulo.height, pBotones.height, pReloj.height)
            layout(ancho, alto) {
                pTitulo.place(0, (alto - pTitulo.height) / 2)
                pBotones.place(ancho - pReloj.width - hueco - pBotones.width, (alto - pBotones.height) / 2)
                pReloj.place(ancho - pReloj.width, (alto - pReloj.height) / 2)
            }
        } else {
            val altoArriba = maxOf(pTitulo.height, pReloj.height)
            val separacion = 8.dp.roundToPx()
            layout(ancho, altoArriba + separacion + pBotones.height) {
                pTitulo.place(0, (altoArriba - pTitulo.height) / 2)
                pReloj.place(ancho - pReloj.width, (altoArriba - pReloj.height) / 2)
                pBotones.place(0, altoArriba + separacion)
            }
        }
    }
}

/** «LUZLINIS», debajo la barra de color y, al lado de la barra, la versión instalada (para saber qué app se tiene). */
@Composable
private fun TituloLuz(version: String) {
    Column {
        BasicText(
            text = "LUZLINIS",
            maxLines = 1,
            onTextLayout = { if (it.hasVisualOverflow) Log.i("LuzCabecera", "titulo-recortado") },
            style = TextStyle(
                color = LuzColors.TextPrimary,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 5.sp,
            ),
        )
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(width = 48.dp, height = 3.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(LuzColors.Accent),
            )
            if (version.isNotEmpty()) {
                Spacer(Modifier.width(10.dp))
                BasicText(
                    text = version,
                    maxLines = 1,
                    style = TextStyle(
                        color = LuzColors.TextSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = 1.sp,
                    ),
                )
            }
        }
    }
}

@Composable
private fun Reloj() {
    val context = LocalContext.current
    val timeFormat = remember { DateFormat.getTimeFormat(context) }
    val dateFormat = remember {
        val pattern = DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEdMMM")
        SimpleDateFormat(pattern, Locale.getDefault())
    }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }

    // Se actualiza una vez por minuto, justo cuando cambia la hora.
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(60_000L - (now % 60_000L))
        }
    }

    Column(horizontalAlignment = Alignment.End) {
        BasicText(
            text = timeFormat.format(Date(now)),
            maxLines = 1,
            style = TextStyle(
                color = LuzColors.TextPrimary,
                fontSize = 26.sp,
                fontWeight = FontWeight.Light,
            ),
        )
        BasicText(
            text = dateFormat.format(Date(now)),
            maxLines = 1,
            style = TextStyle(color = LuzColors.TextSecondary, fontSize = 13.sp),
        )
    }
}
