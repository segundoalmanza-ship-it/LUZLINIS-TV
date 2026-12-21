package com.luzlinis.tv

import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex

private val FONDOS_CANAL = listOf(
    listOf(Color(0xFF3B2A8F), Color(0xFF8E2A9E)),
    listOf(Color(0xFF0E5A8A), Color(0xFF14B8A6)),
    listOf(Color(0xFFB4235E), Color(0xFFFF7A3C)),
    listOf(Color(0xFF1F3A93), Color(0xFF6D3BD8)),
    listOf(Color(0xFF0B6E4F), Color(0xFF5FB36B)),
    listOf(Color(0xFF8A2BE2), Color(0xFFFF4F9A)),
)

// ------------------------------------------------------------------ aplicación

@Composable
internal fun AppTile(
    app: AppEntry,
    entrada: State<Float>,
    pulso: State<Float>,
    peticion: FocusRequester?,
    favorita: Boolean,
    onClick: () -> Unit,
    onMenu: () -> Unit,
    onEnfocar: () -> Unit,
) {
    var enfocado by remember { mutableStateOf(false) }
    val efecto = rememberEfectoFoco(enfocado, 1.09f)
    val forma = RoundedCornerShape(12.dp)
    val alcance = rememberCoroutineScope()
    val menuActual = rememberUpdatedState(onMenu)
    val larga = remember { PulsacionLarga(alcance) { menuActual.value() } }

    Box(
        modifier = Modifier
            .aspectRatio(16f / 9f)
            .zIndex(if (enfocado) 1f else 0f)
            .graphicsLayer {
                val e = entrada.value
                alpha = e
                translationY = (1f - e) * 28f
            }
            .escalaYHalo(efecto, 12.dp, pulso)
            .clip(forma)
            .background(LuzColors.Tile)
            .then(if (peticion != null) Modifier.focusRequester(peticion) else Modifier)
            .onFocusChanged {
                enfocado = it.isFocused
                if (it.isFocused) onEnfocar() else larga.cancelar()
            }
            .onPreviewKeyEvent { larga.alEvento(it.nativeKeyEvent) }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .anilloYBrillo(efecto, 12.dp),
    ) {
        if (app.isBanner) {
            Image(
                bitmap = app.image,
                contentDescription = app.label,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            if (enfocado) {
                BasicText(
                    text = app.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(
                        color = LuzColors.TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Image(bitmap = app.image, contentDescription = null, modifier = Modifier.size(34.dp))
                Spacer(Modifier.height(3.dp))
                BasicText(
                    text = app.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(
                        color = LuzColors.TextPrimary,
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        if (favorita) {
            BasicText(
                text = "★",
                style = TextStyle(color = LuzColors.Orange, fontSize = 11.sp),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 6.dp, top = 3.dp),
            )
        }
    }
}

/** Tarjeta de acción, con el mismo tamaño que las apps (por ejemplo «Añadir apps»). */
@Composable
internal fun AccionTile(
    emoji: String,
    texto: String,
    entrada: State<Float>,
    pulso: State<Float>,
    onClick: () -> Unit,
) {
    var enfocado by remember { mutableStateOf(false) }
    val efecto = rememberEfectoFoco(enfocado, 1.09f)
    val forma = RoundedCornerShape(12.dp)

    Box(
        modifier = Modifier
            .aspectRatio(16f / 9f)
            .zIndex(if (enfocado) 1f else 0f)
            .graphicsLayer {
                val e = entrada.value
                alpha = e
                translationY = (1f - e) * 28f
            }
            .escalaYHalo(efecto, 12.dp, pulso)
            .clip(forma)
            .background(if (enfocado) Color(0x40FFFFFF) else Color(0x1FFFFFFF))
            .onFocusChanged { enfocado = it.isFocused }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .anilloYBrillo(efecto, 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            BasicText(text = emoji, style = TextStyle(fontSize = 24.sp, color = LuzColors.TextPrimary))
            Spacer(Modifier.height(2.dp))
            BasicText(
                text = texto,
                maxLines = 1,
                style = TextStyle(
                    color = LuzColors.TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                ),
            )
        }
    }
}

// ------------------------------------------------------------------ canal en directo

@Composable
internal fun CanalTile(
    canal: Canal,
    ancho: Dp,
    entrada: State<Float>,
    pulso: State<Float>,
    onClick: () -> Unit,
) {
    var enfocado by remember { mutableStateOf(false) }
    val efecto = rememberEfectoFoco(enfocado, 1.08f)
    val forma = RoundedCornerShape(14.dp)
    val colores = remember(canal.id) { FONDOS_CANAL[(canal.id.hashCode() and 0x7fffffff) % FONDOS_CANAL.size] }

    Box(
        modifier = Modifier
            .width(ancho)
            .aspectRatio(16f / 9f)
            .zIndex(if (enfocado) 1f else 0f)
            .graphicsLayer {
                val e = entrada.value
                alpha = e
                translationY = (1f - e) * 28f
            }
            .escalaYHalo(efecto, 14.dp, pulso)
            .clip(forma)
            .background(Brush.linearGradient(colores))
            .onFocusChanged { enfocado = it.isFocused }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .anilloYBrillo(efecto, 14.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            BasicText(text = canal.emoji, style = TextStyle(fontSize = 26.sp, color = Color.White))
            Spacer(Modifier.height(2.dp))
            BasicText(
                text = canal.nombre,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            BasicText(
                text = canal.grupo,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = Color(0xCCFFFFFF), fontSize = 10.sp, textAlign = TextAlign.Center),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(6.dp)
                .clip(RoundedCornerShape(50))
                .background(Color(0x66000000))
                .padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .graphicsLayer { alpha = pulso.value }
                    .clip(CircleShape)
                    .background(Color(0xFFFF4F6D)),
            )
            Spacer(Modifier.width(4.dp))
            BasicText(
                text = "EN VIVO",
                style = TextStyle(color = Color.White, fontSize = 8.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp),
            )
        }
    }
}

// ------------------------------------------------------------------ entrada HDMI

private val FONDO_HDMI_CONECTADA = listOf(Color(0xFF0B5C73), Color(0xFF2B3FA0))
private val FONDO_HDMI_EN_ESPERA = listOf(Color(0xFF5B4A1E), Color(0xFF2E2A45))
private val FONDO_HDMI_SIN_SENAL = listOf(Color(0xFF2F3345), Color(0xFF191B28))

/** Altura de la tarjeta de un puerto HDMI: baja, para que la fila no alargue la pantalla principal. */
internal val ALTO_HDMI = 50.dp

/** Dibujo de un puerto HDMI (la silueta del conector), sin usar ningún logotipo. */
@Composable
private fun IconoHdmi(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(width = 26.dp, height = 17.dp)) {
        val w = size.width
        val h = size.height
        val contorno = Path().apply {
            moveTo(w * 0.04f, h * 0.06f)
            lineTo(w * 0.96f, h * 0.06f)
            lineTo(w * 0.96f, h * 0.58f)
            lineTo(w * 0.80f, h * 0.94f)
            lineTo(w * 0.20f, h * 0.94f)
            lineTo(w * 0.04f, h * 0.58f)
            close()
        }
        drawPath(contorno, color = color, style = Stroke(width = 2.dp.toPx(), join = StrokeJoin.Round))
        // Los contactos del conector.
        for (i in 0 until 5) {
            val x = w * (0.26f + i * 0.12f)
            drawLine(color, Offset(x, h * 0.30f), Offset(x, h * 0.62f), strokeWidth = 1.4.dp.toPx())
        }
    }
}

/** Un puerto HDMI de la TV: su nombre y si llega señal o qué aparato hay enchufado. */
@Composable
internal fun HdmiTile(
    entrada: EntradaHdmi,
    ancho: Dp,
    animacion: State<Float>,
    pulso: State<Float>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var enfocado by remember { mutableStateOf(false) }
    val efecto = rememberEfectoFoco(enfocado, 1.07f)
    val forma = RoundedCornerShape(12.dp)
    val colores = when (entrada.estado) {
        EstadoHdmi.CONECTADA -> FONDO_HDMI_CONECTADA
        EstadoHdmi.EN_ESPERA -> FONDO_HDMI_EN_ESPERA
        EstadoHdmi.SIN_SENAL -> FONDO_HDMI_SIN_SENAL
    }
    val colorPunto = when (entrada.estado) {
        EstadoHdmi.CONECTADA -> Color(0xFF3DDC84)
        EstadoHdmi.EN_ESPERA -> Color(0xFFFFB84D)
        EstadoHdmi.SIN_SENAL -> Color(0xFF8D93A8)
    }
    val textoEstado = when (entrada.estado) {
        EstadoHdmi.CONECTADA -> "Conectado"
        EstadoHdmi.EN_ESPERA -> "En espera"
        EstadoHdmi.SIN_SENAL -> "Sin señal"
    }

    Box(
        modifier = modifier
            .width(ancho)
            .height(ALTO_HDMI)
            .zIndex(if (enfocado) 1f else 0f)
            .graphicsLayer {
                val e = animacion.value
                alpha = e
                translationY = (1f - e) * 28f
            }
            .escalaYHalo(efecto, 12.dp, pulso)
            .clip(forma)
            .background(Brush.linearGradient(colores))
            .onFocusChanged { enfocado = it.isFocused }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .anilloYBrillo(efecto, 12.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconoHdmi(color = if (entrada.estado == EstadoHdmi.SIN_SENAL) Color(0xB3FFFFFF) else Color.White)
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                BasicText(
                    text = entrada.nombre,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .graphicsLayer { alpha = if (entrada.estado == EstadoHdmi.CONECTADA) pulso.value else 1f }
                            .clip(CircleShape)
                            .background(colorPunto),
                    )
                    Spacer(Modifier.width(5.dp))
                    BasicText(
                        text = entrada.detalle ?: textoEstado,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(color = Color(0xD9FFFFFF), fontSize = 10.sp),
                    )
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Gemini

/** Franja fina con el acceso al asistente. No lleva ningún logotipo: solo un micrófono y texto. */
@Composable
internal fun GeminiBanner(entrada: State<Float>, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var enfocado by remember { mutableStateOf(false) }
    val efecto = rememberEfectoFoco(enfocado, 1.02f)
    val forma = RoundedCornerShape(16.dp)
    val fondo = remember {
        Brush.horizontalGradient(listOf(Color(0xFF30237A), Color(0xFF7A2790), Color(0xFFC83A78)))
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(58.dp)
            .graphicsLayer {
                val e = entrada.value
                alpha = e
                translationY = (1f - e) * 20f
            }
            .escalaYHalo(efecto, 16.dp, null)
            .clip(forma)
            .background(fondo)
            .onFocusChanged { enfocado = it.isFocused }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .anilloYBrillo(efecto, 16.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(text = "🎙️", style = TextStyle(fontSize = 26.sp, color = Color.White))
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                BasicText(
                    text = "Gemini",
                    style = TextStyle(color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold),
                )
                BasicText(
                    text = "Pulsa OK para abrir el asistente de tu TV, o usa el botón del micrófono de tu mando",
                    maxLines = 1,
                    style = TextStyle(color = Color(0xCCFFFFFF), fontSize = 12.sp),
                )
            }
            BasicText(
                text = "OK ▸",
                style = TextStyle(color = Color(0xCCFFFFFF), fontSize = 14.sp, fontWeight = FontWeight.Medium),
            )
        }
    }
}
