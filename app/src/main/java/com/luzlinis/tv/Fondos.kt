package com.luzlinis.tv

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Qué clase de fondo hay puesto: un color, un paisaje dibujado por la app, una foto real de Suiza o la foto de la persona. */
internal enum class TipoFondo { COLOR, PAISAJE, FOTO, SUIZA }

@Immutable
internal data class FondoElegido(val tipo: TipoFondo, val indice: Int = 0) {

    /** Lo que se guarda en la TV. */
    val clave: String
        get() = when (tipo) {
            TipoFondo.COLOR -> "color:$indice"
            TipoFondo.PAISAJE -> "paisaje:$indice"
            TipoFondo.SUIZA -> "suiza:$indice"
            TipoFondo.FOTO -> "foto"
        }

    /** Nombre corto para el botón «Fondo: …» de la barra de arriba. */
    val nombre: String
        get() = when (tipo) {
            TipoFondo.COLOR -> LuzBackgrounds.getOrElse(indice) { LuzBackgrounds[0] }.name
            TipoFondo.PAISAJE -> Paisaje.deIndice(indice).corto
            TipoFondo.SUIZA -> "Suiza"
            TipoFondo.FOTO -> "Mi foto"
        }

    /** Nombre completo, para el rótulo del panel. */
    val nombreLargo: String
        get() = when (tipo) {
            TipoFondo.COLOR -> LuzBackgrounds.getOrElse(indice) { LuzBackgrounds[0] }.name
            TipoFondo.PAISAJE -> Paisaje.deIndice(indice).etiqueta
            TipoFondo.SUIZA -> Suiza.deIndice(indice).etiqueta
            TipoFondo.FOTO -> "Tu foto"
        }

    companion object {
        val Predeterminado = FondoElegido(TipoFondo.COLOR, 0)

        fun deClave(clave: String?): FondoElegido? {
            if (clave == null) return null
            if (clave == "foto") return FondoElegido(TipoFondo.FOTO)
            val trozos = clave.split(":")
            val i = trozos.getOrNull(1)?.toIntOrNull() ?: return null
            return when (trozos[0]) {
                "color" -> if (i in LuzBackgrounds.indices) FondoElegido(TipoFondo.COLOR, i) else null
                "paisaje" -> if (i in Paisaje.values().indices) FondoElegido(TipoFondo.PAISAJE, i) else null
                "suiza" -> if (i in Suiza.fotos.indices) FondoElegido(TipoFondo.SUIZA, i) else null
                else -> null
            }
        }
    }
}

/** Nombres de los tres niveles de «Oscurecer» (el velo que se pone sobre paisajes y fotos para que las letras se lean). */
internal val NIVELES_OSCURECIDO = listOf("Suave", "Normal", "Fuerte")

/**
 * El fondo de todo el inicio. Los colores llevan las manchas de luz que se mueven; los paisajes y la foto llevan
 * un velo oscuro (más o menos, según [oscurecido]: 0, 1 o 2) para que las letras se lean siempre.
 */
@Composable
internal fun FondoPantalla(fondo: FondoElegido, foto: ImageBitmap?, oscurecido: Int, ligero: Boolean) {
    val pantalla = LocalPantalla.current
    Box(modifier = Modifier.fillMaxSize()) {
        if (fondo.tipo == TipoFondo.PAISAJE) {
            // Mientras se dibuja el paisaje (un instante) se ve el degradado de siempre.
            Box(modifier = Modifier.fillMaxSize().degradadoSuave(LuzBackgrounds[0].colors))
            val tope = if (ligero) 1920 else 3840
            val ancho = minOf(pantalla.anchoPx, tope).coerceAtLeast(2)
            val alto = (ancho.toLong() * pantalla.altoPx / pantalla.anchoPx.coerceAtLeast(1)).toInt().coerceAtLeast(2)
            val imagen by rememberImagenPaisaje(Paisaje.deIndice(fondo.indice), ancho, alto, cachear = false)
            ImagenDeFondo(imagen, ligero)
            Velo(oscurecido)
        } else if (fondo.tipo == TipoFondo.SUIZA) {
            // Mientras se lee la foto (un instante) se ve el degradado de siempre; al cambiar de foto, la nueva aparece sobre la anterior.
            Box(modifier = Modifier.fillMaxSize().degradadoSuave(LuzBackgrounds[0].colors))
            val contexto = LocalContext.current
            val tope = if (ligero) 1920 else 3840
            val ancho = minOf(pantalla.anchoPx, tope).coerceAtLeast(2)
            val imagen by produceState<ImageBitmap?>(null, fondo.indice, ancho) {
                value = withContext(Dispatchers.IO) {
                    Suiza.cargar(contexto, Suiza.deIndice(fondo.indice), ancho)?.asImageBitmap()
                }
            }
            ImagenDeFondo(imagen, ligero)
            Velo(oscurecido)
        } else if (fondo.tipo == TipoFondo.FOTO && foto != null) {
            ImagenDeFondo(foto, ligero)
            Velo(oscurecido)
        } else {
            val indice = if (fondo.tipo == TipoFondo.COLOR) fondo.indice else 0
            val colores = LuzBackgrounds.getOrElse(indice) { LuzBackgrounds[0] }.colors
            Box(modifier = Modifier.fillMaxSize().degradadoSuave(colores))
            FondoAnimado(ligero)
        }
    }
}

/** La imagen a pantalla completa. Si cambia, la nueva aparece poco a poco sobre la anterior. */
@Composable
private fun ImagenDeFondo(imagen: ImageBitmap?, ligero: Boolean) {
    var actual by remember { mutableStateOf<ImageBitmap?>(null) }
    var anterior by remember { mutableStateOf<ImageBitmap?>(null) }
    val aparicion = remember { Animatable(1f) }

    LaunchedEffect(imagen) {
        if (imagen == null || imagen === actual) return@LaunchedEffect
        if (ligero) {
            actual = imagen
            anterior = null
            return@LaunchedEffect
        }
        anterior = actual
        actual = imagen
        aparicion.snapTo(0f)
        aparicion.animateTo(1f, tween(650))
        anterior = null
    }

    val atras = anterior
    if (atras != null) {
        Image(
            bitmap = atras,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            filterQuality = FilterQuality.High,
            modifier = Modifier.fillMaxSize(),
        )
    }
    val delante = actual
    if (delante != null) {
        Image(
            bitmap = delante,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            filterQuality = FilterQuality.High,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = aparicion.value },
        )
    }
}

/** Oscurece más abajo que arriba: ahí están las tarjetas, y arriba se ve más el fondo. */
@Composable
private fun Velo(nivel: Int) {
    val arriba: Float
    val abajo: Float
    when (nivel) {
        0 -> {
            arriba = 0.06f
            abajo = 0.30f
        }
        2 -> {
            arriba = 0.34f
            abajo = 0.72f
        }
        else -> {
            arriba = 0.16f
            abajo = 0.50f
        }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .degradadoSuave(listOf(Color.Black.copy(alpha = arriba), Color.Black.copy(alpha = abajo))),
    )
}

/**
 * Degradado de arriba abajo con «dither»: los puntitos casi invisibles evitan las bandas que se ven en las
 * zonas oscuras de una pantalla grande con un degradado normal de 8 bits.
 */
internal fun Modifier.degradadoSuave(colores: List<Color>): Modifier = drawWithCache {
    val ancho = size.width
    val alto = size.height
    val primero = colores.firstOrNull() ?: Color.Black
    val lista = if (colores.size >= 2) colores else listOf(primero, primero)
    val pintura = android.graphics.Paint().apply {
        isDither = true
        shader = android.graphics.LinearGradient(
            0f, 0f, 0f, alto,
            lista.map { it.toArgb() }.toIntArray(),
            null,
            android.graphics.Shader.TileMode.CLAMP,
        )
    }
    onDrawBehind {
        drawIntoCanvas { lienzo -> lienzo.nativeCanvas.drawRect(0f, 0f, ancho, alto, pintura) }
    }
}
