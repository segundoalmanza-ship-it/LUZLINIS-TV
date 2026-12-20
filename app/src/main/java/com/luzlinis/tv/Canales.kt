package com.luzlinis.tv

import android.content.Context
import androidx.compose.runtime.Immutable
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/** Un canal de televisión por internet (emisión HLS oficial y gratuita de su propia cadena). */
@Immutable
data class Canal(
    val id: String,
    val nombre: String,
    val grupo: String,
    val emoji: String,
    val url: String,
    /** Código de país si la propia cadena solo deja verla desde allí (por ejemplo «ES»). */
    val solo: String?,
)

/**
 * La lista de canales viene dentro de la app (assets/canales.json). Además, de vez en cuando
 * se mira si hay una lista más nueva en el repositorio: así, si una cadena cambia su dirección,
 * se arregla editando ese archivo, sin tener que volver a instalar la app.
 * Si no hay internet o la lista nueva no es válida, se sigue usando la que ya había.
 */
object Canales {
    private const val ARCHIVO = "canales.json"
    private const val URL_REMOTA =
        "https://raw.githubusercontent.com/segundoalmanza-ship-it/LUZLINIS-TV/main/app/src/main/assets/canales.json"
    private const val CLAVE_JSON = "canales_json"
    private const val CLAVE_INTENTO = "canales_intento"
    private const val ENTRE_INTENTOS_MS = 60L * 60L * 1000L
    private const val MAX_CANALES = 80
    private const val MAX_BYTES = 64 * 1024
    private val ID_VALIDO = Regex("[a-z0-9][a-z0-9-]{0,39}")

    private class Lista(val version: Int, val canales: List<Canal>)

    /** Rápido: lee la lista guardada o la de la app. Es seguro llamarlo desde el hilo principal. */
    fun cargarLocal(context: Context): List<Canal> {
        val prefs = context.getSharedPreferences("luzlinis", Context.MODE_PRIVATE)
        val incluida = leerArchivo(context)
        val guardada = prefs.getString(CLAVE_JSON, null)?.let { parsear(it) }
        val elegida = when {
            guardada == null -> incluida
            incluida == null -> guardada
            incluida.version > guardada.version -> incluida
            else -> guardada
        }
        return elegida?.canales ?: emptyList()
    }

    /** Debe llamarse fuera del hilo principal. Devuelve true si se guardó una lista distinta. */
    fun refrescarRemoto(context: Context, forzar: Boolean = false): Boolean {
        val prefs = context.getSharedPreferences("luzlinis", Context.MODE_PRIVATE)
        val ahora = System.currentTimeMillis()
        if (!forzar && ahora - prefs.getLong(CLAVE_INTENTO, 0L) < ENTRE_INTENTOS_MS) return false
        prefs.edit().putLong(CLAVE_INTENTO, ahora).apply()

        val texto = descargar() ?: return false
        val nueva = parsear(texto) ?: return false
        val actual = prefs.getString(CLAVE_JSON, null)
        if (actual == texto) return false
        // Solo se acepta si no es más antigua que la lista que ya viene en la app.
        val incluida = leerArchivo(context)
        if (incluida != null && nueva.version < incluida.version) return false
        prefs.edit().putString(CLAVE_JSON, texto).apply()
        return true
    }

    private fun leerArchivo(context: Context): Lista? = try {
        val texto = context.assets.open(ARCHIVO).bufferedReader().use { it.readText() }
        parsear(texto)
    } catch (e: Exception) {
        null
    }

    private fun descargar(): String? = try {
        val con = URL(URL_REMOTA).openConnection() as HttpURLConnection
        try {
            con.connectTimeout = 8_000
            con.readTimeout = 10_000
            con.useCaches = false
            if (con.responseCode != 200) {
                null
            } else {
                val salida = ByteArrayOutputStream()
                val bloque = ByteArray(8 * 1024)
                var total = 0
                var demasiado = false
                con.inputStream.use { entrada ->
                    while (true) {
                        val n = entrada.read(bloque)
                        if (n < 0) break
                        total += n
                        if (total > MAX_BYTES) {
                            demasiado = true
                            break
                        }
                        salida.write(bloque, 0, n)
                    }
                }
                if (demasiado) null else salida.toString("UTF-8")
            }
        } finally {
            con.disconnect()
        }
    } catch (e: Exception) {
        null
    }

    /** Solo acepta direcciones https y descarta lo que esté mal escrito, sin romper el resto. */
    private fun parsear(json: String): Lista? = try {
        val raiz = JSONObject(json)
        val version = raiz.optInt("version", 0)
        val arr = raiz.getJSONArray("canales")
        val vistos = HashSet<String>()
        val lista = ArrayList<Canal>()
        for (i in 0 until minOf(arr.length(), MAX_CANALES)) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id", "")
            val nombre = o.optString("nombre", "").trim()
            val url = o.optString("url", "").trim()
            if (!ID_VALIDO.matches(id)) continue
            if (nombre.isEmpty() || nombre.length > 40) continue
            if (!url.startsWith("https://") || url.length > 600) continue
            if (!vistos.add(id)) continue
            val emoji = o.optString("emoji", "").take(8).ifEmpty { "📺" }
            val solo = o.optString("solo", "").takeIf { it.length == 2 }
            lista.add(Canal(id, nombre, o.optString("grupo", "").take(40), emoji, url, solo))
        }
        if (lista.isEmpty()) null else Lista(version, lista)
    } catch (e: Exception) {
        null
    }
}
