package com.luzlinis.tv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import androidx.compose.runtime.Immutable

/**
 * Una foto real de Suiza que viene dentro de la app para ponerla de fondo. Todas tienen licencia libre
 * (Creative Commons) y se piden créditos: por eso cada una lleva su autor y su licencia, que se enseñan en el panel
 * «Fotos de Suiza» y están también en el archivo CREDITOS.md del proyecto.
 */
@Immutable
internal class FotoSuiza(
    /** Nombre del archivo, sin «.jpg», dentro de assets/suiza (y de assets/suiza/mini para la miniatura). */
    val archivo: String,
    /** Cómo se llama la foto en el panel y en el rótulo del fondo. */
    val etiqueta: String,
    val autor: String,
    val licencia: String,
) {
    /** El crédito que pide la licencia: quién la hizo, con qué licencia y de dónde viene. */
    val credito: String
        get() = "Foto: $autor · $licencia · Wikimedia Commons"
}

/**
 * Las fotos de Suiza. Son fotos de Wikimedia Commons, recortadas a 16:9, reducidas a 4K (3840 × 2160) y guardadas
 * como JPEG; las miniaturas son de 640 × 360. En la pantalla se cargan reducidas al tamaño que dibuja la TV.
 */
internal object Suiza {
    private const val TAG = "LuzSuiza"
    private const val CARPETA = "suiza"

    /** Más de esto al decodificar (en píxeles) gasta demasiada memoria en una TV: se reduce más. */
    private const val MAX_PIXELES_DECODIFICAR = 16_000_000

    val fotos: List<FotoSuiza> = listOf(
        FotoSuiza("cervino-lago", "Cervino y lago Grindjisee (Zermatt)", "Roy Egloff", "CC BY-SA 4.0"),
        FotoSuiza("lucerna", "Lucerna: puente de la Capilla", "Roy Egloff", "CC BY-SA 4.0"),
        FotoSuiza("chillon", "Castillo de Chillon y Dents du Midi", "Giles Laurent", "CC BY-SA 4.0"),
        FotoSuiza("arpitetta", "Lago d'Arpitetta (Valais)", "Christian David", "CC BY-SA 4.0"),
        FotoSuiza("cervino-nieve", "Cervino en invierno", "Liridon", "CC BY-SA 4.0"),
        FotoSuiza("aescher", "Posada Äscher (Appenzell)", "Daniel Kraft", "CC BY-SA 3.0"),
        FotoSuiza("bietschhorn", "Bietschhorn (Valais)", "Christian David", "CC BY-SA 4.0"),
        FotoSuiza("crosets", "Capilla de Les Crosets y Dents du Midi", "Christian David", "CC BY-SA 4.0"),
        FotoSuiza("lucomagno", "Paso del Lucomagno", "Agnes Monkelbaan", "CC BY-SA 4.0"),
        FotoSuiza("valere", "Castillo de Valère (Sion)", "Giles Laurent", "CC BY-SA 4.0"),
        FotoSuiza("taney", "Lago de Taney (Valais)", "Christian David", "CC BY-SA 4.0"),
        FotoSuiza("siebenbrunnen", "Cascadas de Siebenbrunnen (Lenk)", "Roy Egloff", "CC BY-SA 4.0"),
        FotoSuiza("pilatus", "Vista desde el Pilatus", "Tobi 87", "CC BY-SA 3.0"),
        FotoSuiza("cervino-ocaso", "Cervino al atardecer", "Sam Ferrara (Unsplash)", "CC0"),
        FotoSuiza("leman", "Lago Lemán desde Chillon", "Dmitry A. Mottl", "CC BY-SA 4.0"),
        FotoSuiza("sils", "Sils Maria (Engadina)", "Hansueli Krapf", "CC BY-SA 3.0"),
    )

    fun deIndice(indice: Int): FotoSuiza = fotos[indice.coerceIn(0, fotos.size - 1)]

    /**
     * La foto para el fondo: se lee reducida a lo justo para que no tenga menos de [anchoObjetivo] píxeles de ancho
     * (la lectura reducida solo salta de dos en dos: 3840, 1920, 960…), así nunca se ve más borrosa de lo que la pantalla
     * puede mostrar ni gasta más memoria de la necesaria. Es trabajo de lectura y descompresión: se llama fuera del hilo
     * principal. Devuelve null si no se pudo leer.
     */
    fun cargar(contexto: Context, foto: FotoSuiza, anchoObjetivo: Int): Bitmap? {
        val ruta = "$CARPETA/${foto.archivo}.jpg"
        try {
            val limites = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contexto.assets.open(ruta).use { BitmapFactory.decodeStream(it, null, limites) }
            val ancho0 = limites.outWidth
            val alto0 = limites.outHeight
            if (ancho0 <= 0 || alto0 <= 0) return null

            var muestreo = 1
            while (ancho0 / (muestreo * 2) >= anchoObjetivo) muestreo *= 2
            while ((ancho0 / muestreo).toLong() * (alto0 / muestreo) > MAX_PIXELES_DECODIFICAR) muestreo *= 2

            var leida: Bitmap? = null
            repeat(3) {
                if (leida == null) {
                    try {
                        val opciones = BitmapFactory.Options().apply {
                            inSampleSize = muestreo
                            inPreferredConfig = Bitmap.Config.ARGB_8888
                        }
                        leida = contexto.assets.open(ruta).use { BitmapFactory.decodeStream(it, null, opciones) }
                    } catch (e: OutOfMemoryError) {
                        // Poca memoria: se vuelve a intentar con la mitad de píxeles por lado.
                        muestreo *= 2
                    }
                }
            }
            val resultado = leida
            if (resultado == null) {
                Log.w(TAG, "no se pudo leer la foto: ${foto.archivo}")
            } else {
                Log.i(TAG, "foto cargada: ${foto.archivo} ${resultado.width}x${resultado.height}")
            }
            return resultado
        } catch (e: Exception) {
            Log.w(TAG, "no se pudo leer la foto ${foto.archivo}: ${e.javaClass.simpleName}")
            return null
        }
    }

    /** La miniatura de la foto (640 × 360), para la cuadrícula del panel. */
    fun miniatura(contexto: Context, foto: FotoSuiza): Bitmap? = try {
        contexto.assets.open("$CARPETA/mini/${foto.archivo}.jpg").use { BitmapFactory.decodeStream(it) }
    } catch (e: Exception) {
        Log.w(TAG, "no se pudo leer la miniatura ${foto.archivo}: ${e.javaClass.simpleName}")
        null
    } catch (e: OutOfMemoryError) {
        null
    }
}
