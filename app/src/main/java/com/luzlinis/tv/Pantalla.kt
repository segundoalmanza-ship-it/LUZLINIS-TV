package com.luzlinis.tv

import android.content.SharedPreferences
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

private const val TAG = "LuzPantalla"

/** Clave de la preferencia donde se guarda el tamaño de la interfaz elegido. */
internal const val KEY_TAMANO = "tamano_interfaz"

/** A partir de este ancho (en píxeles) la TV dibuja la interfaz en 4K y las imágenes de las apps se hacen al doble. */
private const val ANCHO_PX_4K = 2560

/**
 * Tamaños de la interfaz. La app se dibuja siempre como si la pantalla midiera [anchoDiseno] dp de ancho
 * (cuanto menos, más grande se ve todo), sea cual sea la densidad que declare la TV: así se ve igual de
 * proporcionada en un 4K de 75" que en una TV pequeña de 1080p.
 */
internal enum class TamanoInterfaz(val etiqueta: String, val anchoDiseno: Float) {
    PEQUENO("Pequeño", 1100f),
    NORMAL("Normal", 960f),
    GRANDE("Grande", 840f),
    MUY_GRANDE("Muy grande", 740f),
    ;

    companion object {
        fun deIndice(indice: Int): TamanoInterfaz = values().getOrElse(indice) { NORMAL }
    }
}

internal fun leerTamano(prefs: SharedPreferences): TamanoInterfaz =
    TamanoInterfaz.deIndice(prefs.getInt(KEY_TAMANO, TamanoInterfaz.NORMAL.ordinal))

/** Lo que mide la pantalla de esta TV y cómo se dibuja la interfaz encima. */
@Immutable
internal class Pantalla(
    /** Píxeles que dibuja la TV. Muchas TV 4K dibujan la interfaz en 1080p y la amplían ellas. */
    val anchoPx: Int,
    val altoPx: Int,
    /** Píxeles por dp que declara la TV y el ancho en dp que eso da. */
    val densidadTv: Float,
    val anchoTvDp: Int,
    /** Ancho de diseño elegido y cuánto hay que agrandar (>1) o reducir (<1) la interfaz para lograrlo. */
    val anchoDp: Int,
    val factor: Float,
    /** 1 = imágenes de las apps a 320×180; 2 = a 640×360 (pantalla de 4K). */
    val escalaImagen: Int,
)

internal val LocalPantalla = staticCompositionLocalOf { Pantalla(1920, 1080, 2f, 960, 960, 1f, 1) }

/** Doble de resolución para las imágenes de las apps solo si la pantalla es de 4K y la TV tiene memoria de sobra. */
internal fun escalaImagenPara(anchoPx: Int, ligero: Boolean): Int = if (!ligero && anchoPx >= ANCHO_PX_4K) 2 else 1

internal fun calcularPantalla(
    densidadTv: Float,
    anchoTvDp: Int,
    anchoPx: Int,
    altoPx: Int,
    tamano: TamanoInterfaz,
    ligero: Boolean,
): Pantalla {
    val ancho = anchoTvDp.coerceAtLeast(1)
    val factor = (ancho / tamano.anchoDiseno).coerceIn(0.5f, 3f)
    return Pantalla(
        anchoPx = anchoPx,
        altoPx = altoPx,
        densidadTv = densidadTv,
        anchoTvDp = ancho,
        anchoDp = (ancho / factor).toInt(),
        factor = factor,
        escalaImagen = escalaImagenPara(anchoPx, ligero),
    )
}

/**
 * Ajusta toda la interfaz al tamaño real de la pantalla: cambia la densidad para que el ancho de diseño
 * sea siempre el elegido. Todo lo que se dibuja (textos, formas, tarjetas) es vectorial, así que a más
 * píxeles se ve más nítido, sin cambiar las proporciones.
 */
@Composable
internal fun PantallaAdaptada(tamano: TamanoInterfaz, contenido: @Composable () -> Unit) {
    val real = LocalDensity.current
    val anchoTvDp = LocalConfiguration.current.screenWidthDp
    val contexto = LocalContext.current
    val metricas = contexto.resources.displayMetrics
    val ligero = remember { esDispositivoLigero(contexto) }

    val pantalla = remember(real.density, anchoTvDp, metricas.widthPixels, metricas.heightPixels, tamano, ligero) {
        calcularPantalla(real.density, anchoTvDp, metricas.widthPixels, metricas.heightPixels, tamano, ligero)
    }
    val densidad = remember(real.density, real.fontScale, pantalla.factor) {
        Density(density = real.density * pantalla.factor, fontScale = real.fontScale)
    }

    LaunchedEffect(pantalla) {
        Log.i(
            TAG,
            "pantalla px=${pantalla.anchoPx}x${pantalla.altoPx} densidad-tv=${pantalla.densidadTv} " +
                "ancho-tv-dp=${pantalla.anchoTvDp} tamano=${tamano.etiqueta} diseno-dp=${pantalla.anchoDp} " +
                "factor=${pantalla.factor} imagenes=${pantalla.escalaImagen}x",
        )
    }

    CompositionLocalProvider(LocalDensity provides densidad, LocalPantalla provides pantalla) {
        contenido()
    }
}
