package com.luzlinis.tv

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import android.util.Size
import java.io.File
import java.io.FileOutputStream
import kotlin.math.sqrt

/** Una foto del almacenamiento de la TV o de un USB, para elegirla de fondo. */
internal class FotoGaleria(val uri: Uri, val nombre: String)

/**
 * La foto de fondo de la persona. Se copia dentro de la app (reducida a lo que cabe en la pantalla) para que siga
 * ahí aunque se quite el USB. Nada sale de la TV: no se sube ni se comparte.
 */
internal object Fotos {
    private const val TAG = "LuzFotos"
    private const val ARCHIVO = "fondo.jpg"
    private const val TEMPORAL = "fondo.tmp"

    /** Más de esto al decodificar (en píxeles) gasta demasiada memoria en una TV: se reduce más. */
    private const val MAX_PIXELES_DECODIFICAR = 16_000_000

    private fun archivo(contexto: Context): File = File(contexto.filesDir, ARCHIVO)

    fun existe(contexto: Context): Boolean = archivo(contexto).let { it.isFile && it.length() > 0 }

    fun quitar(contexto: Context) {
        archivo(contexto).delete()
        File(contexto.filesDir, TEMPORAL).delete()
    }

    /** Las fotos de la TV y de los USB, de la más nueva a la más antigua. */
    fun listar(contexto: Context, maximo: Int = 160): List<FotoGaleria> {
        val lista = ArrayList<FotoGaleria>()
        try {
            val base = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            val columnas = arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME)
            val orden = MediaStore.Images.Media.DATE_ADDED + " DESC"
            contexto.contentResolver.query(base, columnas, null, null, orden)?.use { cursor ->
                val columnaId = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val columnaNombre = cursor.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME)
                while (cursor.moveToNext() && lista.size < maximo) {
                    val nombre = if (columnaNombre >= 0) cursor.getString(columnaNombre) ?: "" else ""
                    lista.add(FotoGaleria(ContentUris.withAppendedId(base, cursor.getLong(columnaId)), nombre))
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "no se pudo leer la galería: ${e.javaClass.simpleName}")
        }
        return lista
    }

    /** Miniatura de una foto de la galería (al menos del tamaño pedido, salvo que la foto sea más pequeña). */
    fun miniatura(contexto: Context, uri: Uri, ancho: Int, alto: Int): Bitmap? {
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                return contexto.contentResolver.loadThumbnail(uri, Size(ancho, alto), null)
            } catch (e: Exception) {
                // se prueba leyendo la foto entera, reducida
            }
        }
        return try {
            decodificar(contexto, uri, ancho, alto)
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    /**
     * Copia la foto elegida dentro de la app: girada como se hizo (EXIF) y reducida para que no pase de [anchoMax]
     * de ancho ni gaste memoria de más. Devuelve false si no se pudo leer.
     */
    fun guardar(contexto: Context, uri: Uri, anchoMax: Int): Boolean {
        try {
            val resolver = contexto.contentResolver
            val limites = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            val flujoLimites = resolver.openInputStream(uri) ?: return false
            flujoLimites.use { BitmapFactory.decodeStream(it, null, limites) }
            val ancho0 = limites.outWidth
            val alto0 = limites.outHeight
            if (ancho0 <= 0 || alto0 <= 0) return false

            val giro = leerGiro(contexto, uri)
            val girada = giro % 180 != 0
            val anchoFinal0 = if (girada) alto0 else ancho0
            val altoFinal0 = if (girada) ancho0 else alto0

            // Tamaño final: cabe en el ancho de la pantalla y no tiene más de 1,6 pantallas de píxeles (fotos verticales).
            val maxPixeles = anchoMax.toDouble() * (anchoMax * 9.0 / 16.0) * 1.6
            val reduccion = minOf(
                1.0,
                anchoMax.toDouble() / anchoFinal0,
                sqrt(maxPixeles / (anchoFinal0.toDouble() * altoFinal0)),
            )
            val anchoObjetivo = (anchoFinal0 * reduccion).toInt().coerceAtLeast(2)
            val altoObjetivo = (altoFinal0 * reduccion).toInt().coerceAtLeast(2)

            // La lectura reducida se hace en potencias de 2, dejándola siempre algo más grande que el resultado.
            var muestreo = 1
            while (ancho0 / (muestreo * 2) >= (if (girada) altoObjetivo else anchoObjetivo) &&
                alto0 / (muestreo * 2) >= (if (girada) anchoObjetivo else altoObjetivo)
            ) {
                muestreo *= 2
            }
            while ((ancho0 / muestreo).toLong() * (alto0 / muestreo) > MAX_PIXELES_DECODIFICAR) muestreo *= 2

            val opciones = BitmapFactory.Options().apply {
                inSampleSize = muestreo
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val leida = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opciones) } ?: return false

            val matriz = Matrix()
            if (giro != 0) matriz.postRotate(giro.toFloat())
            val escalaX = anchoObjetivo.toFloat() / (if (girada) leida.height else leida.width)
            if (escalaX < 0.999f) matriz.postScale(escalaX, escalaX)
            val lista = if (matriz.isIdentity) leida else Bitmap.createBitmap(leida, 0, 0, leida.width, leida.height, matriz, true)
            if (lista !== leida) leida.recycle()

            val temporal = File(contexto.filesDir, TEMPORAL)
            val guardado = FileOutputStream(temporal).use { salida -> lista.compress(Bitmap.CompressFormat.JPEG, 92, salida) }
            lista.recycle()
            if (!guardado) {
                temporal.delete()
                return false
            }
            val destino = archivo(contexto)
            if (!temporal.renameTo(destino)) {
                temporal.copyTo(destino, overwrite = true)
                temporal.delete()
            }
            Log.i(TAG, "foto guardada ${anchoObjetivo}x$altoObjetivo giro=$giro muestreo=$muestreo")
            return true
        } catch (e: Exception) {
            Log.w(TAG, "no se pudo guardar la foto: ${e.javaClass.simpleName}")
            return false
        } catch (e: OutOfMemoryError) {
            Log.w(TAG, "sin memoria para guardar la foto")
            return false
        }
    }

    /** La foto guardada, lista para dibujar: como mucho de [anchoMax] de ancho. null si no hay o no se pudo leer. */
    fun cargar(contexto: Context, anchoMax: Int): Bitmap? {
        val f = archivo(contexto)
        if (!f.isFile) return null
        return try {
            val limites = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.path, limites)
            if (limites.outWidth <= 0) return null
            var muestreo = 1
            while (limites.outWidth / (muestreo * 2) >= anchoMax) muestreo *= 2
            val opciones = BitmapFactory.Options().apply {
                inSampleSize = muestreo
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeFile(f.path, opciones)
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    private fun decodificar(contexto: Context, uri: Uri, anchoMin: Int, altoMin: Int): Bitmap? {
        val resolver = contexto.contentResolver
        val limites = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, limites) }
        if (limites.outWidth <= 0 || limites.outHeight <= 0) return null
        var muestreo = 1
        while (limites.outWidth / (muestreo * 2) >= anchoMin && limites.outHeight / (muestreo * 2) >= altoMin) muestreo *= 2
        val opciones = BitmapFactory.Options().apply {
            inSampleSize = muestreo
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opciones) }
    }

    /** Cuántos grados hay que girar la foto (los móviles la guardan de lado y lo anotan en EXIF). */
    private fun leerGiro(contexto: Context, uri: Uri): Int {
        if (Build.VERSION.SDK_INT < 24) return 0
        return try {
            contexto.contentResolver.openInputStream(uri)?.use { flujo ->
                val exif = android.media.ExifInterface(flujo)
                when (exif.getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, android.media.ExifInterface.ORIENTATION_NORMAL)) {
                    android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90
                    android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180
                    android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270
                    else -> 0
                }
            } ?: 0
        } catch (e: Exception) {
            0
        }
    }
}
