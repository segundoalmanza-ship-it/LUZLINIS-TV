package com.luzlinis.tv

import android.text.format.DateFormat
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
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Todo lo que el inicio puede pedirle a la app. Así HomeScreen no necesita conocer la actividad. */
class HomeAcciones(
    val lanzarApp: (AppEntry) -> Unit,
    val siguienteFondo: () -> Unit,
    val abrirAjustes: () -> Unit,
    val abrirCanal: (Canal) -> Unit,
    val abrirGemini: () -> Unit,
    val elegirCiudad: (Ciudad) -> Unit,
    val actualizarTiempo: () -> Unit,
    val pedirRolInicio: () -> Unit,
    val abrirAccesibilidad: () -> Unit,
    val abrirInicioOriginal: () -> Unit,
    val abrirTienda: () -> Unit,
    val abrirDownloader: () -> Unit,
    val buscarEnTienda: (String) -> Unit,
    val abrirInformacion: (AppEntry) -> Unit,
    val desinstalar: (AppEntry) -> Unit,
)

internal enum class Panel { NINGUNO, TIEMPO, ACTIVAR, MIS_APPS }

private const val HUECO = 14

@Composable
fun HomeScreen(
    apps: List<AppEntry>,
    loaded: Boolean,
    canales: List<Canal>,
    wallpaper: LuzBackground,
    homeTick: Int,
    resumeTick: Int,
    tiempo: Tiempo?,
    tiempoEstado: TiempoEstado,
    ciudad: Ciudad,
    inicioFijo: Boolean,
    personalizar: PersonalizarApps,
    acciones: HomeAcciones,
) {
    val contexto = LocalContext.current
    val ligero = remember { esDispositivoLigero(contexto) }
    val gridState = rememberLazyGridState()
    val primerFoco = remember { FocusRequester() }
    val focoGemini = remember { FocusRequester() }
    var panel by remember { mutableStateOf(Panel.NINGUNO) }
    var appElegida by remember { mutableStateOf<AppEntry?>(null) }

    // Favoritas (en su orden) y el resto de apps visibles.
    val favoritasClaves = personalizar.favoritas
    val ocultas = personalizar.ocultas
    val porClave = remember(apps) { apps.associateBy { it.key } }
    val favoritasApps = remember(favoritasClaves, porClave) { favoritasClaves.mapNotNull { porClave[it] } }
    val resto = remember(apps, favoritasClaves, ocultas) {
        apps.filter { it.key !in ocultas && it.key !in favoritasClaves }
    }
    val hayApps = favoritasApps.isNotEmpty() || resto.isNotEmpty()

    // Tamaños según el ancho de la pantalla: apps pequeñas, y más columnas cuanto más grande es la TV.
    val anchoPantalla = LocalConfiguration.current.screenWidthDp
    val columnas = when {
        anchoPantalla >= 1200 -> 8
        anchoPantalla >= 840 -> 7
        else -> 5
    }
    val anchoApp = ((anchoPantalla - 104 - (columnas - 1) * HUECO) / columnas).coerceAtLeast(80).dp
    val anchoCanal = anchoApp * 1.55f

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

    // Foco inicial: la primera app. Si no cabe en pantalla todavía, el banner de arriba.
    LaunchedEffect(hayApps) {
        if (hayApps) {
            repeat(4) {
                withFrameNanos { }
                if (runCatching { primerFoco.requestFocus() }.isSuccess) return@LaunchedEffect
                delay(100)
            }
            runCatching { focoGemini.requestFocus() }
        }
    }

    // Tras cambiar favoritas u ocultas, el foco vuelve a la primera app (la tarjeta pudo cambiar de sitio).
    LaunchedEffect(favoritasClaves, ocultas) {
        withFrameNanos { }
        withFrameNanos { }
        runCatching { primerFoco.requestFocus() }
    }

    // Pulsar Inicio estando ya en el launcher: cerrar paneles, volver arriba y a la primera app.
    LaunchedEffect(homeTick) {
        if (homeTick > 0) {
            panel = Panel.NINGUNO
            appElegida = null
            gridState.scrollToItem(0)
            withFrameNanos { }
            runCatching { primerFoco.requestFocus() }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(wallpaper.colors)),
    ) {
        FondoAnimado(ligero)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 40.dp, vertical = 22.dp),
        ) {
            Header(
                nombreFondo = wallpaper.name,
                tiempo = tiempo,
                tiempoEstado = tiempoEstado,
                ciudad = ciudad,
                inicioFijo = inicioFijo,
                alTiempo = { panel = Panel.TIEMPO },
                alFondo = acciones.siguienteFondo,
                alMisApps = { panel = Panel.MIS_APPS },
                alAjustes = acciones.abrirAjustes,
                alActivar = { panel = Panel.ACTIVAR },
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
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 14.dp),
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

                if (favoritasApps.isNotEmpty()) {
                    item(key = "t-fav", span = { GridItemSpan(maxLineSpan) }) { Seccion("Favoritas") }
                    itemsIndexed(favoritasApps, key = { _, a -> "f-" + a.key }) { i, app ->
                        AppTile(
                            app = app,
                            entrada = rememberEntrada(i + 4, intro),
                            pulso = pulso,
                            peticion = if (i == 0) primerFoco else null,
                            favorita = true,
                            onClick = { acciones.lanzarApp(app) },
                            onMenu = { appElegida = app },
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
                        peticion = if (i == 0 && favoritasApps.isEmpty()) primerFoco else null,
                        favorita = false,
                        onClick = { acciones.lanzarApp(app) },
                        onMenu = { appElegida = app },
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
                alCerrar = { panel = Panel.NINGUNO },
            )
            Panel.MIS_APPS -> PanelMisApps(
                apps = apps,
                personalizar = personalizar,
                acciones = acciones,
                alElegirApp = { appElegida = it },
                alCerrar = { panel = Panel.NINGUNO },
            )
            Panel.NINGUNO -> Unit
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
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 2.sp,
        ),
        modifier = Modifier.padding(start = 6.dp, top = 6.dp),
    )
}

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
) {
    val textoTiempo = when {
        tiempo != null -> Weather.emoji(tiempo.codigo, tiempo.esDia) + " " + tiempo.temperatura + "° " + ciudad.nombre
        tiempoEstado == TiempoEstado.CARGANDO -> "Tiempo…"
        else -> "Tiempo no disponible"
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            BasicText(
                text = "LUZLINIS",
                maxLines = 1,
                style = TextStyle(
                    color = LuzColors.TextPrimary,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 5.sp,
                ),
            )
            Spacer(Modifier.height(5.dp))
            Box(
                modifier = Modifier
                    .size(width = 48.dp, height = 3.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(LuzColors.Accent),
            )
        }

        BotonLuz(textoTiempo, alTiempo, compacto = true)
        BotonLuz("Fondo: $nombreFondo", alFondo, compacto = true)
        BotonLuz("Mis apps", alMisApps, compacto = true)
        BotonLuz("Ajustes", alAjustes, compacto = true)
        BotonLuz(
            texto = if (inicioFijo) "Inicio fijo ✓" else "Activar",
            onClick = alActivar,
            compacto = true,
            marcado = !inicioFijo,
        )
        Spacer(Modifier.width(6.dp))
        Reloj()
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
