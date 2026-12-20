package com.luzlinis.tv

import android.content.SharedPreferences
import androidx.compose.runtime.Immutable
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

/**
 * El tiempo viene de Open-Meteo (open-meteo.com): gratis, sin clave y sin cuenta.
 * Sus datos se publican con licencia CC BY 4.0, por eso el panel del tiempo muestra
 * siempre «Datos del tiempo: Open-Meteo.com».
 */

@Immutable
data class Ciudad(val id: String, val nombre: String, val lat: Double, val lon: Double)

@Immutable
data class DiaPrevision(val etiqueta: String, val codigo: Int, val max: Int, val min: Int)

@Immutable
data class Tiempo(
    val ciudad: String,
    val temperatura: Int,
    val sensacion: Int,
    val humedad: Int,
    val viento: Int,
    val codigo: Int,
    val esDia: Boolean,
    val dias: List<DiaPrevision>,
    /** Momento (milisegundos) en que se descargó. */
    val actualizado: Long,
)

enum class TiempoEstado { CARGANDO, LISTO, ERROR }

object Ciudades {
    val todas: List<Ciudad> = listOf(
        Ciudad("madrid", "Madrid", 40.4168, -3.7038),
        Ciudad("barcelona", "Barcelona", 41.3874, 2.1686),
        Ciudad("valencia", "Valencia", 39.4699, -0.3763),
        Ciudad("sevilla", "Sevilla", 37.3891, -5.9845),
        Ciudad("zaragoza", "Zaragoza", 41.6488, -0.8891),
        Ciudad("malaga", "Málaga", 36.7213, -4.4214),
        Ciudad("murcia", "Murcia", 37.9922, -1.1307),
        Ciudad("palma", "Palma", 39.5696, 2.6502),
        Ciudad("las-palmas", "Las Palmas", 28.1235, -15.4363),
        Ciudad("bilbao", "Bilbao", 43.2630, -2.9350),
        Ciudad("alicante", "Alicante", 38.3452, -0.4810),
        Ciudad("cordoba", "Córdoba", 37.8882, -4.7794),
        Ciudad("valladolid", "Valladolid", 41.6523, -4.7245),
        Ciudad("vigo", "Vigo", 42.2406, -8.7207),
        Ciudad("gijon", "Gijón", 43.5322, -5.6611),
        Ciudad("granada", "Granada", 37.1773, -3.5986),
        Ciudad("a-coruna", "A Coruña", 43.3623, -8.4115),
        Ciudad("vitoria", "Vitoria-Gasteiz", 42.8467, -2.6716),
        Ciudad("tenerife", "Santa Cruz de Tenerife", 28.4636, -16.2518),
        Ciudad("pamplona", "Pamplona", 42.8125, -1.6458),
        Ciudad("santander", "Santander", 43.4623, -3.8100),
        Ciudad("toledo", "Toledo", 39.8628, -4.0273),
        Ciudad("badajoz", "Badajoz", 38.8794, -6.9707),
        Ciudad("oviedo", "Oviedo", 43.3614, -5.8593),
        Ciudad("ciudad-de-mexico", "Ciudad de México", 19.4326, -99.1332),
        Ciudad("buenos-aires", "Buenos Aires", -34.6037, -58.3816),
        Ciudad("bogota", "Bogotá", 4.7110, -74.0721),
        Ciudad("lima", "Lima", -12.0464, -77.0428),
        Ciudad("santiago", "Santiago de Chile", -33.4489, -70.6693),
        Ciudad("caracas", "Caracas", 10.4806, -66.9036),
        Ciudad("quito", "Quito", -0.1807, -78.4678),
        Ciudad("montevideo", "Montevideo", -34.9011, -56.1645),
        Ciudad("miami", "Miami", 25.7617, -80.1918),
        Ciudad("nueva-york", "Nueva York", 40.7128, -74.0060),
        Ciudad("londres", "Londres", 51.5074, -0.1278),
        Ciudad("paris", "París", 48.8566, 2.3522),
        Ciudad("lisboa", "Lisboa", 38.7223, -9.1393),
        Ciudad("berlin", "Berlín", 52.5200, 13.4050),
        Ciudad("roma", "Roma", 41.9028, 12.4964),
    )

    fun porId(id: String?): Ciudad? = todas.firstOrNull { it.id == id }

    /** Primera vez: la ciudad que corresponde a la zona horaria de la TV. */
    fun predeterminada(): Ciudad {
        val zona = TimeZone.getDefault().id
        val id = when {
            zona == "Atlantic/Canary" -> "las-palmas"
            zona == "America/Mexico_City" -> "ciudad-de-mexico"
            zona.startsWith("America/Argentina") || zona == "America/Buenos_Aires" -> "buenos-aires"
            zona == "America/Bogota" -> "bogota"
            zona == "America/Lima" -> "lima"
            zona == "America/Santiago" -> "santiago"
            zona == "America/Caracas" -> "caracas"
            zona == "America/Guayaquil" -> "quito"
            zona == "America/Montevideo" -> "montevideo"
            zona == "America/New_York" -> "nueva-york"
            zona == "Europe/London" -> "londres"
            zona == "Europe/Paris" -> "paris"
            zona == "Europe/Lisbon" -> "lisboa"
            zona == "Europe/Berlin" -> "berlin"
            zona == "Europe/Rome" -> "roma"
            else -> "madrid"
        }
        return porId(id) ?: todas.first()
    }
}

object Weather {
    private const val BASE = "https://api.open-meteo.com/v1/forecast"

    fun direccion(c: Ciudad): String = String.format(
        Locale.US,
        "%s?latitude=%.4f&longitude=%.4f" +
            "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,wind_speed_10m,is_day" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min" +
            "&forecast_days=5&timezone=auto",
        BASE,
        c.lat,
        c.lon,
    )

    /** Debe llamarse fuera del hilo principal. Devuelve el JSON tal cual, o null si falla. */
    fun descargarJson(c: Ciudad): String? = try {
        val con = URL(direccion(c)).openConnection() as HttpURLConnection
        try {
            con.connectTimeout = 8_000
            con.readTimeout = 10_000
            con.requestMethod = "GET"
            con.useCaches = false
            con.setRequestProperty("Accept", "application/json")
            con.setRequestProperty("User-Agent", "LUZLINIS-TV (launcher personal sin publicidad)")
            if (con.responseCode == 200) con.inputStream.bufferedReader().use { it.readText() } else null
        } finally {
            con.disconnect()
        }
    } catch (e: Exception) {
        null
    }

    fun parsear(json: String, ciudad: Ciudad, ahora: Long): Tiempo? = try {
        val raiz = JSONObject(json)
        val actual = raiz.getJSONObject("current")
        val diario = raiz.getJSONObject("daily")
        val fechas = diario.getJSONArray("time")
        val codigos = diario.getJSONArray("weather_code")
        val maximas = diario.getJSONArray("temperature_2m_max")
        val minimas = diario.getJSONArray("temperature_2m_min")
        val n = minOf(fechas.length(), codigos.length(), maximas.length(), minimas.length())
        val dias = (0 until n).map { i ->
            DiaPrevision(
                etiqueta = etiquetaDia(fechas.getString(i), i),
                codigo = codigos.optInt(i, -1),
                max = maximas.getDouble(i).roundToInt(),
                min = minimas.getDouble(i).roundToInt(),
            )
        }
        val temperatura = actual.getDouble("temperature_2m")
        Tiempo(
            ciudad = ciudad.nombre,
            temperatura = temperatura.roundToInt(),
            sensacion = actual.optDouble("apparent_temperature", temperatura).roundToInt(),
            humedad = actual.optInt("relative_humidity_2m", 0),
            viento = actual.optDouble("wind_speed_10m", 0.0).roundToInt(),
            codigo = actual.optInt("weather_code", -1),
            esDia = actual.optInt("is_day", 1) == 1,
            dias = dias,
            actualizado = ahora,
        )
    } catch (e: Exception) {
        null
    }

    fun guardar(prefs: SharedPreferences, ciudad: Ciudad, json: String, ahora: Long) {
        prefs.edit()
            .putString("tiempo_json_" + ciudad.id, json)
            .putLong("tiempo_hora_" + ciudad.id, ahora)
            .apply()
    }

    /** Lo último descargado para esa ciudad, si no tiene más de [maxEdadMs]. */
    fun leerCache(prefs: SharedPreferences, ciudad: Ciudad, maxEdadMs: Long): Tiempo? {
        val json = prefs.getString("tiempo_json_" + ciudad.id, null) ?: return null
        val hora = prefs.getLong("tiempo_hora_" + ciudad.id, 0L)
        if (System.currentTimeMillis() - hora > maxEdadMs) return null
        return parsear(json, ciudad, hora)
    }

    private fun etiquetaDia(fecha: String, posicion: Int): String {
        if (posicion == 0) return "Hoy"
        if (posicion == 1) return "Mañana"
        return try {
            val entrada = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            entrada.timeZone = TimeZone.getTimeZone("UTC")
            val dia = entrada.parse(fecha) ?: return fecha
            val salida = SimpleDateFormat("EEE", Locale("es", "ES"))
            salida.timeZone = TimeZone.getTimeZone("UTC")
            salida.format(dia).trimEnd('.').replaceFirstChar { it.uppercase() }
        } catch (e: Exception) {
            fecha
        }
    }

    fun descripcion(codigo: Int): String = when (codigo) {
        0 -> "Despejado"
        1 -> "Casi despejado"
        2 -> "Parcialmente nublado"
        3 -> "Nublado"
        45 -> "Niebla"
        48 -> "Niebla con escarcha"
        51 -> "Llovizna débil"
        53 -> "Llovizna"
        55 -> "Llovizna intensa"
        56 -> "Llovizna helada"
        57 -> "Llovizna helada intensa"
        61 -> "Lluvia débil"
        63 -> "Lluvia"
        65 -> "Lluvia fuerte"
        66 -> "Lluvia helada"
        67 -> "Lluvia helada fuerte"
        71 -> "Nieve débil"
        73 -> "Nieve"
        75 -> "Nieve fuerte"
        77 -> "Granizo fino"
        80 -> "Chubascos débiles"
        81 -> "Chubascos"
        82 -> "Chubascos fuertes"
        85 -> "Chubascos de nieve"
        86 -> "Chubascos de nieve fuertes"
        95 -> "Tormenta"
        96 -> "Tormenta con granizo"
        99 -> "Tormenta con granizo fuerte"
        else -> "Tiempo variable"
    }

    /** Un emoji sencillo por tipo de tiempo (no son logotipos de nadie). */
    fun emoji(codigo: Int, esDia: Boolean = true): String = when (codigo) {
        0 -> if (esDia) "☀️" else "🌙"
        1 -> if (esDia) "🌤️" else "🌙"
        2 -> if (esDia) "⛅" else "☁️"
        3 -> "☁️"
        45, 48 -> "🌫️"
        51, 53, 55 -> "🌦️"
        56, 57, 66, 67 -> "🌧️"
        61, 63, 65 -> "🌧️"
        71, 73, 75, 77, 85, 86 -> "🌨️"
        80, 81, 82 -> "🌦️"
        95, 96, 99 -> "⛈️"
        else -> "🌡️"
    }
}
