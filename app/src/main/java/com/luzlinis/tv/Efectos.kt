package com.luzlinis.tv

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** true en TV con poca memoria: se quitan los adornos que más cuestan y se dejan los básicos. */
fun esDispositivoLigero(context: Context): Boolean = try {
    (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).isLowRamDevice
} catch (e: Exception) {
    false
}

/**
 * Lo que se anima cuando una tarjeta recibe el foco del mando: rebote al agrandarse,
 * borde de color que aparece y un destello que la cruza una vez.
 * Los valores se leen al dibujar (no al componer), así que animar no obliga a recomponer.
 */
@Stable
class EfectoFoco internal constructor(
    val escala: State<Float>,
    val anillo: State<Float>,
    val brillo: Animatable<Float, AnimationVector1D>,
)

@Composable
fun rememberEfectoFoco(enfocado: Boolean, escalaMaxima: Float): EfectoFoco {
    val escala = animateFloatAsState(
        targetValue = if (enfocado) escalaMaxima else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 430f),
        label = "escala",
    )
    val anillo = animateFloatAsState(
        targetValue = if (enfocado) 1f else 0f,
        animationSpec = tween(durationMillis = 150),
        label = "anillo",
    )
    val brillo = remember { Animatable(1f) }
    LaunchedEffect(enfocado) {
        if (enfocado) {
            brillo.snapTo(0f)
            brillo.animateTo(1f, tween(durationMillis = 700, easing = FastOutSlowInEasing))
        }
    }
    return remember { EfectoFoco(escala, anillo, brillo) }
}

/** Escala con rebote y un halo suave alrededor. Va ANTES de recortar la forma de la tarjeta. */
fun Modifier.escalaYHalo(efecto: EfectoFoco, radio: Dp, pulso: State<Float>?): Modifier = this
    .graphicsLayer {
        val s = efecto.escala.value
        scaleX = s
        scaleY = s
    }
    .drawBehind {
        val a = efecto.anillo.value
        if (a > 0.01f) {
            val extra = 8.dp.toPx()
            val latido = pulso?.value ?: 1f
            drawRoundRect(
                color = LuzColors.Pink.copy(alpha = 0.30f * a * latido),
                topLeft = Offset(-extra, -extra),
                size = Size(size.width + extra * 2f, size.height + extra * 2f),
                cornerRadius = CornerRadius(radio.toPx() + extra),
            )
        }
    }

/** Borde de color y destello. Va DESPUÉS de recortar la forma, para que quede dentro de la tarjeta. */
fun Modifier.anilloYBrillo(efecto: EfectoFoco, radio: Dp): Modifier = this.drawWithContent {
    drawContent()
    val a = efecto.anillo.value
    if (a > 0.01f) {
        val grosor = 3.dp.toPx()
        drawRoundRect(
            brush = LuzColors.Accent,
            topLeft = Offset(grosor / 2f, grosor / 2f),
            size = Size(size.width - grosor, size.height - grosor),
            cornerRadius = CornerRadius(radio.toPx() - grosor / 2f),
            alpha = a,
            style = Stroke(width = grosor),
        )
    }
    val p = efecto.brillo.value
    if (p < 1f) {
        val w = size.width
        val x = -w * 0.5f + p * w * 2f
        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(Color.Transparent, Color(0x40FFFFFF), Color.Transparent),
                start = Offset(x, 0f),
                end = Offset(x + w * 0.5f, size.height * 0.5f),
            ),
        )
    }
}

/**
 * Aparición escalonada de las tarjetas al abrir el launcher (solo durante los primeros segundos).
 * Las que aparecen más tarde, al desplazarse, salen ya visibles.
 */
@Composable
fun rememberEntrada(posicion: Int, activa: Boolean): State<Float> {
    val progreso = remember { Animatable(if (activa) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (progreso.value < 1f) {
            delay(posicion.coerceAtMost(30) * 35L)
            progreso.animateTo(1f, tween(durationMillis = 420, easing = FastOutSlowInEasing))
        }
    }
    return progreso.asState()
}

/**
 * Tres manchas de luz muy suaves que se desplazan despacio por el fondo.
 * Cada mancha es una imagen que se crea una sola vez y solo se mueve: es barato para la TV.
 */
@Composable
fun FondoAnimado(ligero: Boolean) {
    if (ligero) return
    // En una pantalla grande (4K) las manchas se estiran mucho: con más puntos y «dither» no se ven escalones.
    val lado = 512
    val rosa = remember { crearMancha(0x55FF4F9A, lado) }
    val naranja = remember { crearMancha(0x40FF9A3C, lado) }
    val violeta = remember { crearMancha(0x556A3DE8, lado) }
    val transicion = rememberInfiniteTransition(label = "manchas")
    val a = transicion.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(26_000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "a",
    )
    val b = transicion.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(34_000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "b",
    )
    val c = transicion.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(41_000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "c",
    )

    Box(modifier = Modifier.fillMaxSize()) {
        Image(
            bitmap = rosa,
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier
                .align(Alignment.TopStart)
                .size(560.dp)
                .graphicsLayer {
                    translationX = (-140f + 320f * a.value) * density
                    translationY = (-120f + 200f * b.value) * density
                },
        )
        Image(
            bitmap = naranja,
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .size(520.dp)
                .graphicsLayer {
                    translationX = (120f - 300f * b.value) * density
                    translationY = (100f - 220f * c.value) * density
                },
        )
        Image(
            bitmap = violeta,
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .size(600.dp)
                .graphicsLayer {
                    translationX = (200f - 380f * c.value) * density
                    translationY = (-160f + 280f * a.value) * density
                },
        )
    }
}

private fun crearMancha(colorCentro: Int, lado: Int): ImageBitmap {
    val bitmap = Bitmap.createBitmap(lado, lado, Bitmap.Config.ARGB_8888)
    val lienzo = Canvas(bitmap)
    val r = lado / 2f
    val pintura = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    val sinColor = colorCentro and 0x00FFFFFF
    pintura.shader = RadialGradient(
        r,
        r,
        r,
        intArrayOf(colorCentro, sinColor),
        floatArrayOf(0f, 1f),
        Shader.TileMode.CLAMP,
    )
    lienzo.drawCircle(r, r, r, pintura)
    return bitmap.asImageBitmap()
}
