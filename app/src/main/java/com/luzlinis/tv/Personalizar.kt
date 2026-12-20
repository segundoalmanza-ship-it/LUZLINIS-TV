package com.luzlinis.tv

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Lo que la persona decide sobre sus apps: cuáles son favoritas (y en qué orden)
 * y cuáles quiere ocultar del inicio. Se guarda en la propia TV, no se envía a ningún sitio.
 */
class PersonalizarApps(private val prefs: SharedPreferences) {

    var favoritas: List<String> by mutableStateOf(leerLista(CLAVE_FAVORITAS))
        private set

    var ocultas: Set<String> by mutableStateOf(leerLista(CLAVE_OCULTAS).toSet())
        private set

    fun esFavorita(key: String): Boolean = key in favoritas

    fun esOculta(key: String): Boolean = key in ocultas

    /** Una app favorita nunca está oculta: marcarla la vuelve a mostrar. */
    fun alternarFavorita(key: String) {
        if (key in favoritas) {
            favoritas = favoritas - key
        } else {
            favoritas = favoritas + key
            ocultas = ocultas - key
        }
        guardar()
    }

    /** Ocultar una app la quita también de favoritas. */
    fun alternarOculta(key: String) {
        if (key in ocultas) {
            ocultas = ocultas - key
        } else {
            ocultas = ocultas + key
            favoritas = favoritas - key
        }
        guardar()
    }

    /** Mueve una favorita [paso] puestos (−1 a la izquierda, +1 a la derecha). */
    fun mover(key: String, paso: Int) {
        val desde = favoritas.indexOf(key)
        if (desde < 0) return
        val hasta = (desde + paso).coerceIn(0, favoritas.size - 1)
        if (hasta == desde) return
        val nueva = favoritas.toMutableList()
        nueva.removeAt(desde)
        nueva.add(hasta, key)
        favoritas = nueva
        guardar()
    }

    fun restablecer() {
        favoritas = emptyList()
        ocultas = emptySet()
        guardar()
    }

    private fun guardar() {
        prefs.edit()
            .putString(CLAVE_FAVORITAS, favoritas.joinToString(","))
            .putString(CLAVE_OCULTAS, ocultas.joinToString(","))
            .apply()
    }

    private fun leerLista(clave: String): List<String> =
        (prefs.getString(clave, "") ?: "").split(',').filter { it.isNotBlank() }

    private companion object {
        const val CLAVE_FAVORITAS = "apps_favoritas"
        const val CLAVE_OCULTAS = "apps_ocultas"
    }
}

/**
 * Acciones que se hacen con el sistema de la TV: abrir su tienda de apps, la información
 * de una app o el aviso para desinstalarla. LUZLINIS no descarga ni instala nada por su cuenta.
 */
object AccionesApps {
    private val TIENDAS = listOf("com.android.vending")
    private const val DOWNLOADER = "com.esaba.downloader"

    /** Abre la tienda de apps de la TV (Google Play en las TV con Android TV / Google TV). */
    fun abrirTienda(c: Context): Boolean {
        for (paquete in TIENDAS) {
            if (abrirPaquete(c, paquete)) return true
        }
        return false
    }

    /** Busca una app por su nombre dentro de la tienda. */
    fun buscarEnTienda(c: Context, nombre: String): Boolean {
        val busqueda = Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=" + Uri.encode(nombre) + "&c=apps"))
            .setPackage("com.android.vending")
        return lanzar(c, busqueda) || abrirTienda(c)
    }

    /** Abre Downloader (para instalar apps desde un enlace) o, si no está, su página en la tienda. */
    fun abrirDownloader(c: Context): Boolean {
        if (abrirPaquete(c, DOWNLOADER)) return true
        val ficha = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$DOWNLOADER"))
            .setPackage("com.android.vending")
        return lanzar(c, ficha)
    }

    fun abrirInformacion(c: Context, paquete: String): Boolean =
        lanzar(c, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$paquete")))

    /** Android enseña su propio aviso de confirmación: aquí no se borra nada sin que la persona acepte. */
    fun desinstalar(c: Context, paquete: String): Boolean =
        lanzar(c, Intent(Intent.ACTION_DELETE, Uri.parse("package:$paquete")))

    private fun abrirPaquete(c: Context, paquete: String): Boolean {
        val pm = c.packageManager
        val intent = pm.getLeanbackLaunchIntentForPackage(paquete) ?: pm.getLaunchIntentForPackage(paquete)
        return intent != null && lanzar(c, intent)
    }

    private fun lanzar(c: Context, intent: Intent): Boolean = try {
        c.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: Exception) {
        false
    }
}
