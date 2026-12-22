package com.luzlinis.tv

import android.util.Log
import android.view.KeyEvent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay

// ------------------------------------------------------------------ piezas comunes

/**
 * Ventana flotante sobre el inicio. «Atrás» del mando la cierra (o vuelve un paso, según [alAtras]).
 * [alTecla] ve primero todas las teclas del panel (si devuelve true, nadie más las recibe).
 * Además, un OK que ya estaba pulsado al abrirse el panel no activa nada (ver [FiltroOk]).
 * [velo] es lo que se oscurece el inicio detrás del panel; con [lateral] el panel ocupa una franja a la derecha,
 * a todo lo alto, para que se vea el resto de la pantalla (por ejemplo, el fondo que se está eligiendo).
 */
@Composable
internal fun PanelBase(
    titulo: String,
    alAtras: () -> Unit,
    ancho: Dp = 780.dp,
    alTecla: ((KeyEvent) -> Boolean)? = null,
    velo: Color = Color(0xCC05030D),
    lateral: Boolean = false,
    contenido: @Composable ColumnScope.() -> Unit,
) {
    val filtro = remember { FiltroOk(titulo) }
    val pantalla = LocalPantalla.current
    Dialog(
        onDismissRequest = alAtras,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        // Un diálogo es otra ventana y no hereda cómo se adapta la interfaz a la pantalla: se aplica de nuevo.
        val real = LocalDensity.current
        val densidad = remember(real.density, real.fontScale, pantalla.factor) {
            Density(density = real.density * pantalla.factor, fontScale = real.fontScale)
        }
        CompositionLocalProvider(LocalDensity provides densidad, LocalPantalla provides pantalla) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onPreviewKeyEvent { evento ->
                        val tecla = evento.nativeKeyEvent
                        when {
                            alTecla != null && alTecla(tecla) -> true
                            filtro.descartar(tecla) -> true
                            else -> false
                        }
                    }
                    .background(velo),
                contentAlignment = if (lateral) Alignment.CenterEnd else Alignment.Center,
            ) {
                val forma = RoundedCornerShape(24.dp)
                Column(
                    modifier = Modifier
                        .then(if (lateral) Modifier.padding(16.dp).fillMaxHeight() else Modifier.heightIn(max = 500.dp))
                        // Nunca más ancho que la pantalla (en el tamaño «Muy grande» cabe menos).
                        .width(minOf(ancho, (pantalla.anchoDp - 48).dp))
                        .clip(forma)
                        .background(Color(0xF2171029))
                        .border(1.dp, Color(0x33FFFFFF), forma)
                        .padding(horizontal = if (lateral) 20.dp else 32.dp, vertical = if (lateral) 20.dp else 24.dp),
                ) {
                    BasicText(
                        text = titulo,
                        style = TextStyle(color = LuzColors.TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold),
                    )
                    Spacer(Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .size(width = 48.dp, height = 3.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(LuzColors.Accent),
                    )
                    Spacer(Modifier.height(16.dp))
                    contenido()
                }
            }
        }
    }
}

/** Pide el foco para [peticion] en cuanto el panel está en pantalla. */
@Composable
internal fun FocoInicial(peticion: FocusRequester, clave: Any? = Unit) {
    LaunchedEffect(clave) {
        withFrameNanos { }
        runCatching { peticion.requestFocus() }
    }
}

/**
 * Botón redondeado del mando: crece con rebote, se ilumina y lleva un borde de color al enfocarlo.
 * [denso] lo hace algo más estrecho todavía (la barra de arriba, cuando todos sus botones tienen que caber en una línea).
 */
@Composable
internal fun BotonLuz(
    texto: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    peticion: FocusRequester? = null,
    compacto: Boolean = false,
    marcado: Boolean = false,
    denso: Boolean = false,
    avisarRecorte: Boolean = false,
) {
    var enfocado by remember { mutableStateOf(false) }
    val efecto = rememberEfectoFoco(enfocado, 1.06f)
    val radio = if (compacto) 16.dp else 20.dp
    val forma = RoundedCornerShape(radio)
    val fondo = when {
        enfocado -> LuzColors.ButtonFocused
        marcado -> LuzColors.Pink.copy(alpha = 0.28f)
        else -> LuzColors.Button
    }
    // Con [avisarRecorte], si el texto no cabe y se acorta con «…», queda anotado en el registro (la prueba lo lee).
    val medirTexto: (TextLayoutResult) -> Unit = { resultado ->
        if (avisarRecorte && resultado.hasVisualOverflow) Log.i("LuzCabecera", "boton-recortado: $texto")
    }

    Box(
        modifier = modifier
            .escalaYHalo(efecto, radio, null)
            .clip(forma)
            .background(fondo)
            .then(if (peticion != null) Modifier.focusRequester(peticion) else Modifier)
            .onFocusChanged { enfocado = it.isFocused }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .anilloYBrillo(efecto, radio)
            .padding(
                horizontal = if (denso) 11.dp else if (compacto) 14.dp else 20.dp,
                vertical = if (compacto) 7.dp else 10.dp,
            ),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = texto,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = medirTexto,
            style = TextStyle(
                color = LuzColors.TextPrimary,
                fontSize = if (denso) 13.sp else if (compacto) 14.sp else 16.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
            ),
        )
    }
}

/** Fila de una lista (por ejemplo, una app) con icono opcional, nombre y una nota a la derecha. */
@Composable
internal fun FilaLuz(
    texto: String,
    nota: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icono: ImageBitmap? = null,
    peticion: FocusRequester? = null,
) {
    var enfocado by remember { mutableStateOf(false) }
    val efecto = rememberEfectoFoco(enfocado, 1.02f)
    val forma = RoundedCornerShape(14.dp)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .escalaYHalo(efecto, 14.dp, null)
            .clip(forma)
            .background(if (enfocado) LuzColors.ButtonFocused else LuzColors.Button)
            .then(if (peticion != null) Modifier.focusRequester(peticion) else Modifier)
            .onFocusChanged { enfocado = it.isFocused }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .anilloYBrillo(efecto, 14.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icono != null) {
            Image(bitmap = icono, contentDescription = null, modifier = Modifier.size(32.dp))
            Spacer(Modifier.width(14.dp))
        }
        BasicText(
            text = texto,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(color = LuzColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Medium),
            modifier = Modifier.weight(1f),
        )
        if (nota.isNotEmpty()) {
            Spacer(Modifier.width(12.dp))
            BasicText(text = nota, maxLines = 1, style = TextStyle(color = LuzColors.TextSecondary, fontSize = 14.sp))
        }
    }
}

// ------------------------------------------------------------------ el tiempo

@Composable
internal fun PanelTiempo(
    estado: TiempoEstado,
    tiempo: Tiempo?,
    ciudad: Ciudad,
    alElegirCiudad: (Ciudad) -> Unit,
    alActualizar: () -> Unit,
    alCerrar: () -> Unit,
) {
    var eligiendo by remember { mutableStateOf(false) }
    PanelBase(
        titulo = if (eligiendo) "Elige tu ciudad" else "El tiempo",
        alAtras = { if (eligiendo) eligiendo = false else alCerrar() },
    ) {
        if (eligiendo) {
            SelectorCiudad(ciudad) { elegida ->
                alElegirCiudad(elegida)
                eligiendo = false
            }
        } else {
            DetalleTiempo(estado, tiempo, ciudad, alCambiar = { eligiendo = true }, alActualizar, alCerrar)
        }
    }
}

@Composable
private fun DetalleTiempo(
    estado: TiempoEstado,
    tiempo: Tiempo?,
    ciudad: Ciudad,
    alCambiar: () -> Unit,
    alActualizar: () -> Unit,
    alCerrar: () -> Unit,
) {
    val primero = remember { FocusRequester() }
    FocoInicial(primero)

    if (tiempo != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicText(text = Weather.emoji(tiempo.codigo, tiempo.esDia), style = TextStyle(fontSize = 64.sp))
            Spacer(Modifier.width(18.dp))
            Column {
                BasicText(
                    text = "${tiempo.temperatura}°",
                    style = TextStyle(color = LuzColors.TextPrimary, fontSize = 52.sp, fontWeight = FontWeight.Light),
                )
                BasicText(
                    text = Weather.descripcion(tiempo.codigo) + "  ·  " + ciudad.nombre,
                    style = TextStyle(color = LuzColors.TextSecondary, fontSize = 18.sp),
                )
            }
            Spacer(Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.End) {
                val estilo = TextStyle(color = LuzColors.TextSecondary, fontSize = 16.sp)
                BasicText(text = "Sensación ${tiempo.sensacion}°", style = estilo)
                BasicText(text = "Humedad ${tiempo.humedad}%", style = estilo)
                BasicText(text = "Viento ${tiempo.viento} km/h", style = estilo)
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (dia in tiempo.dias) {
                DiaPrevisto(dia, Modifier.weight(1f))
            }
        }
    } else {
        BasicText(
            text = if (estado == TiempoEstado.CARGANDO) "Descargando el tiempo…" else "No se pudo descargar el tiempo. Comprueba tu conexión a internet.",
            style = TextStyle(color = LuzColors.TextSecondary, fontSize = 18.sp),
        )
    }

    Spacer(Modifier.height(18.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        BotonLuz("Cambiar ciudad", alCambiar, peticion = primero)
        BotonLuz("Actualizar", alActualizar)
        BotonLuz("Cerrar", alCerrar)
    }
    Spacer(Modifier.height(10.dp))
    BasicText(
        text = "Datos del tiempo: Open-Meteo.com (licencia CC BY 4.0)",
        style = TextStyle(color = LuzColors.TextSecondary, fontSize = 12.sp),
    )
}

@Composable
private fun DiaPrevisto(dia: DiaPrevision, modifier: Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(LuzColors.Button)
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BasicText(text = dia.etiqueta, style = TextStyle(color = LuzColors.TextSecondary, fontSize = 14.sp))
        BasicText(text = Weather.emoji(dia.codigo), style = TextStyle(fontSize = 30.sp))
        BasicText(
            text = "${dia.max}° / ${dia.min}°",
            style = TextStyle(color = LuzColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium),
        )
    }
}

@Composable
private fun SelectorCiudad(actual: Ciudad, alElegir: (Ciudad) -> Unit) {
    val ciudades = Ciudades.todas
    val seleccion = remember { FocusRequester() }
    val posicion = ciudades.indexOfFirst { it.id == actual.id }.coerceAtLeast(0)
    val estadoLista = rememberLazyGridState(initialFirstVisibleItemIndex = posicion)
    FocoInicial(seleccion)

    LazyVerticalGrid(
        state = estadoLista,
        columns = GridCells.Fixed(3),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 6.dp, horizontal = 4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 340.dp),
    ) {
        items(ciudades, key = { it.id }) { ciudad ->
            BotonLuz(
                texto = ciudad.nombre,
                onClick = { alElegir(ciudad) },
                modifier = Modifier.fillMaxWidth(),
                peticion = if (ciudad.id == actual.id) seleccion else null,
                marcado = ciudad.id == actual.id,
            )
        }
    }
}

// ------------------------------------------------------------------ apartado «Activar»

@Composable
internal fun PanelActivar(
    refresco: Int,
    acciones: HomeAcciones,
    alAyuda: () -> Unit,
    alCerrar: () -> Unit,
) {
    val contexto = LocalContext.current
    var toques by remember { mutableIntStateOf(0) }
    val porDefecto = remember(refresco, toques) { Activacion.esInicioPredeterminado(contexto) }
    val servicio = remember(refresco, toques) { Activacion.servicioActivado(contexto) }
    // Se probó a encender «Mantener inicio» y sigue apagado: casi seguro lo bloquea Android (ajustes restringidos).
    val fallido = remember(refresco, toques) { Activacion.encendidoFallido(contexto) }
    val primero = remember { FocusRequester() }
    // Al volver de Accesibilidad con el servicio apagado, el foco pasa solo a la ayuda.
    LaunchedEffect(fallido) {
        if (fallido) {
            delay(600) // deja que Android devuelva el foco a esta ventana antes de moverlo
            runCatching { primero.requestFocus() }
        }
    }

    PanelBase(titulo = "Dejar LUZLINIS como inicio", alAtras = alCerrar) {
        // Dentro del panel: así el botón ya existe cuando se pide el foco.
        FocoInicial(primero)
        Estado("Android abre LUZLINIS al pulsar Inicio", porDefecto)
        Spacer(Modifier.height(6.dp))
        Estado("Servicio «Mantener inicio» (Accesibilidad)", servicio)
        if (fallido) {
            Spacer(Modifier.height(6.dp))
            AvisoBloqueo()
        }
        Spacer(Modifier.height(14.dp))
        BasicText(
            text = "Prueba primero «Elegir LUZLINIS como inicio». Si tu TV sigue abriendo su inicio de fábrica al pulsar Inicio, activa también «Mantener inicio»: " +
                "solo vigila qué pantalla se abre para volver a LUZLINIS; no lee ni guarda nada de lo que ves.",
            style = TextStyle(color = LuzColors.TextSecondary, fontSize = 14.sp),
        )
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BotonLuz("Elegir LUZLINIS como inicio", { acciones.pedirRolInicio(); toques++ }, peticion = if (fallido) null else primero)
            BotonLuz("Activar «Mantener inicio»", { acciones.abrirAccesibilidad() })
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BotonLuz("Abrir el inicio original (pausa 5 min)", { acciones.abrirInicioOriginal() }, compacto = true)
            BotonLuz("Se apaga solo: ver pasos", alAyuda, compacto = true, peticion = if (fallido) primero else null)
            BotonLuz("Cerrar", alCerrar, compacto = true)
        }
        Spacer(Modifier.height(12.dp))
        BasicText(
            text = "Si el interruptor de «Mantener inicio» se apaga solo, es el bloqueo de Android a las apps instaladas a mano («ajustes restringidos»): " +
                "pulsa «Se apaga solo: ver pasos».",
            style = TextStyle(color = LuzColors.TextSecondary, fontSize = 12.sp),
        )
    }
}

/** Ayuda para cuando el interruptor de «Mantener inicio» se apaga solo: los «ajustes restringidos» de Android 13 o posterior. */
@Composable
internal fun PanelBloqueo(
    refresco: Int,
    acciones: HomeAcciones,
    alCerrar: () -> Unit,
) {
    val contexto = LocalContext.current
    var toques by remember { mutableIntStateOf(0) }
    val servicio = remember(refresco, toques) { Activacion.servicioActivado(contexto) }
    val primero = remember { FocusRequester() }

    PanelBase(titulo = "Si el interruptor se apaga solo", alAtras = alCerrar) {
        FocoInicial(primero)
        Estado("Servicio «Mantener inicio» (Accesibilidad)", servicio)
        Spacer(Modifier.height(12.dp))
        BasicText(
            text = "Android bloquea los interruptores de Accesibilidad de las apps que no vienen de la tienda («ajustes restringidos»). " +
                "Se quita una sola vez:",
            style = TextStyle(color = LuzColors.TextSecondary, fontSize = 14.sp),
        )
        Spacer(Modifier.height(8.dp))
        Paso("1", "Pulsa «1 · Accesibilidad», entra en «Mantener LUZLINIS como inicio» y pulsa OK en «Habilitar». Saldrá un aviso: acéptalo.")
        Paso("2", "Pulsa «2 · Ajustes de LUZLINIS» y, si ves «Permitir ajustes restringidos» (a veces en el menú de los tres puntos o en «Más»), actívalo.")
        Paso("3", "Vuelve a pulsar «1 · Accesibilidad» y pulsa OK en «Habilitar»: ahora se queda encendido.")
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            BotonLuz("1 · Accesibilidad", { acciones.abrirAccesibilidad(); toques++ }, peticion = primero)
            BotonLuz("2 · Ajustes de LUZLINIS", { acciones.abrirAjustesApp(); toques++ })
            BotonLuz("Volver", alCerrar, compacto = true)
        }
        Spacer(Modifier.height(10.dp))
        BasicText(
            text = "Muchas TV no traen «Permitir ajustes restringidos». Entonces hay que darlo una sola vez por ADB (desde un ordenador o con una app de ADB): " +
                "adb shell appops set com.luzlinis.tv ACCESS_RESTRICTED_SETTINGS allow",
            style = TextStyle(color = LuzColors.TextSecondary, fontSize = 12.sp),
        )
    }
}

@Composable
private fun Paso(numero: String, texto: String) {
    Row(modifier = Modifier.padding(vertical = 3.dp)) {
        BasicText(
            text = numero,
            modifier = Modifier.width(26.dp),
            style = TextStyle(color = LuzColors.Pink, fontSize = 18.sp, fontWeight = FontWeight.Bold),
        )
        BasicText(
            text = texto,
            modifier = Modifier.weight(1f),
            style = TextStyle(color = LuzColors.TextPrimary, fontSize = 15.sp),
        )
    }
}

/** Aviso naranja: se probó a encender «Mantener inicio» y sigue apagado. */
@Composable
private fun AvisoBloqueo() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(12.dp)
                .clip(RoundedCornerShape(50))
                .background(Color(0xFFFFB020)),
        )
        Spacer(Modifier.width(10.dp))
        BasicText(
            text = "Sigue apagado. Si se apagó solo, es el bloqueo de Android",
            style = TextStyle(color = LuzColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Medium),
        )
    }
}

@Composable
private fun Estado(texto: String, activo: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(12.dp)
                .clip(RoundedCornerShape(50))
                .background(if (activo) Color(0xFF3DDC84) else Color(0xFFFFB020)),
        )
        Spacer(Modifier.width(10.dp))
        BasicText(
            text = (if (activo) "Sí · " else "No · ") + texto,
            style = TextStyle(color = LuzColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Medium),
        )
    }
}
