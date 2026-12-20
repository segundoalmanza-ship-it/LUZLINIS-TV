package com.luzlinis.tv

import android.view.KeyEvent
import androidx.compose.foundation.Image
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.ui.input.key.KeyEvent as TeclaCompose

/**
 * Pulsación larga de OK (o tecla Menú) sobre una tarjeta: abre el menú de esa app.
 * [marca] recuerda que ya se abrió el menú, para que al soltar OK no se abra también la app.
 */
internal fun teclaLarga(evento: TeclaCompose, marca: BooleanArray, abrirMenu: () -> Unit): Boolean {
    val e = evento.nativeKeyEvent
    if (e.keyCode == KeyEvent.KEYCODE_MENU) {
        if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) abrirMenu()
        return true
    }
    val esOk = e.keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
        e.keyCode == KeyEvent.KEYCODE_ENTER ||
        e.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
    if (!esOk) return false

    if (e.action == KeyEvent.ACTION_DOWN) {
        if (e.repeatCount == 0) {
            marca[0] = false
            return false
        }
        if (!marca[0]) {
            marca[0] = true
            abrirMenu()
        }
        return true
    }
    if (e.action == KeyEvent.ACTION_UP && marca[0]) {
        marca[0] = false
        return true
    }
    return false
}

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
) {
    var enfocado by remember { mutableStateOf(false) }
    val efecto = rememberEfectoFoco(enfocado, 1.09f)
    val forma = RoundedCornerShape(12.dp)
    val marcaLarga = remember { BooleanArray(1) }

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
            .onFocusChanged { enfocado = it.isFocused }
            .onPreviewKeyEvent { teclaLarga(it, marcaLarga, onMenu) }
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
                        fontSize = 11.sp,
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
                        fontSize = 11.sp,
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
                    fontSize = 11.sp,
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
                    text = "Pulsa OK para hablar con el asistente de tu TV",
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
