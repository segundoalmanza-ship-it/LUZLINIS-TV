package com.luzlinis.tv

import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher

/**
 * Apartado «Activar»: ayudas para que el botón Inicio abra LUZLINIS y no el inicio de fábrica.
 *
 * Hay dos caminos y se pueden usar a la vez:
 *  1. Pedirle a Android que LUZLINIS sea la pantalla de inicio (no todas las TV lo permiten).
 *  2. El ayudante «Mantener inicio» (ver [Ayudante]): una app diminuta aparte, que LUZLINIS lleva dentro y instala, con un
 *     servicio de Accesibilidad que, cuando se abre el inicio de fábrica, abre LUZLINIS. Es el único truco que funciona
 *     en muchas TV con Google TV. Va aparte porque Android bloquea el interruptor de Accesibilidad de las apps
 *     instaladas a mano (Downloader, USB…) y LUZLINIS casi siempre se instala así.
 */
object Activacion {
    private const val TAG = "LuzInicio"
    private const val PREFS = "luzlinis_inicio"
    private const val K_INTENTO_SERVICIO = "intento_servicio"

    enum class Resultado { YA, PEDIDO, AJUSTES, NINGUNO }

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ---------------------------------------------------------------- estado

    /** true si Android ya abre LUZLINIS al pulsar Inicio. */
    @Suppress("DEPRECATION")
    fun esInicioPredeterminado(c: Context): Boolean = try {
        val consulta = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val info = c.packageManager.resolveActivity(consulta, PackageManager.MATCH_DEFAULT_ONLY)
        info?.activityInfo?.packageName == c.packageName
    } catch (e: Exception) {
        false
    }

    /** true si el servicio «Mantener inicio» (el del ayudante) está activado en Accesibilidad. */
    fun servicioActivado(c: Context): Boolean = Ayudante.servicioActivado(c)

    fun inicioFijo(c: Context): Boolean = esInicioPredeterminado(c) || servicioActivado(c)

    /**
     * Android 13 y posteriores bloquean el interruptor de Accesibilidad de las apps instaladas a mano
     * (no desde una tienda): el interruptor se apaga solo hasta que se permiten los «ajustes restringidos».
     * Una app no puede preguntarle a Android si está bloqueada (lo prohíbe con una SecurityException), así que
     * se deduce de lo que pasó: true si ya se abrió Accesibilidad desde aquí para encender el servicio y sigue apagado.
     */
    fun encendidoFallido(c: Context): Boolean {
        val p = prefs(c)
        if (servicioActivado(c)) {
            if (p.getBoolean(K_INTENTO_SERVICIO, false)) p.edit().remove(K_INTENTO_SERVICIO).apply()
            return false
        }
        return p.getBoolean(K_INTENTO_SERVICIO, false)
    }

    // ---------------------------------------------------------------- acciones del apartado

    /** Pide a Android que LUZLINIS sea la pantalla de inicio. */
    fun pedirRolInicio(a: ComponentActivity, lanzador: ActivityResultLauncher<Intent>): Resultado {
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                val rm = a.getSystemService(RoleManager::class.java)
                if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME)) {
                    if (rm.isRoleHeld(RoleManager.ROLE_HOME)) return Resultado.YA
                    lanzador.launch(rm.createRequestRoleIntent(RoleManager.ROLE_HOME))
                    return Resultado.PEDIDO
                }
            } catch (e: Exception) {
                Log.w(TAG, "no se pudo pedir el rol de inicio: ${e.javaClass.simpleName}")
            }
        }
        return if (abrir(a, Intent(Settings.ACTION_HOME_SETTINGS))) Resultado.AJUSTES else Resultado.NINGUNO
    }

    /** Abre Accesibilidad y apunta que se intentó encender el servicio (ver [encendidoFallido]). */
    fun abrirAjustesAccesibilidad(c: Context): Boolean {
        val abierto = abrir(c, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        if (abierto && !servicioActivado(c)) prefs(c).edit().putBoolean(K_INTENTO_SERVICIO, true).apply()
        return abierto
    }

    /** Abre el inicio de fábrica y le pide al ayudante que no vuelva a abrir LUZLINIS durante unos minutos. */
    fun abrirInicioOriginal(c: Context, minutos: Int = 5): Boolean {
        val destino = iniciosDeFabrica(c, forzar = true).firstOrNull() ?: return false
        // Antes de abrirlo: si el ayudante está activo, vería el inicio de fábrica y volvería a abrir LUZLINIS enseguida.
        Ayudante.pausar(c, minutos)
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_HOME)
            .setComponent(destino)
        return abrir(c, intent)
    }

    private fun abrir(c: Context, intent: Intent): Boolean = try {
        c.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: Exception) {
        false
    }

    // ---------------------------------------------------------------- inicios de fábrica

    private var cacheInicios: List<ComponentName> = emptyList()
    private var cacheHora = 0L

    /** Pantallas de inicio instaladas que no son LUZLINIS ni de configuración. */
    @Suppress("DEPRECATION")
    fun iniciosDeFabrica(c: Context, forzar: Boolean = false): List<ComponentName> {
        val ahora = SystemClock.elapsedRealtime()
        if (!forzar && cacheHora != 0L && ahora - cacheHora < 60_000L) return cacheInicios
        val lista = ArrayList<ComponentName>()
        try {
            val consulta = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            for (r in c.packageManager.queryIntentActivities(consulta, 0)) {
                val a = r.activityInfo ?: continue
                if (a.packageName == c.packageName || a.packageName == Ayudante.PAQUETE || excluido(a.packageName)) continue
                lista.add(ComponentName(a.packageName, a.name))
                val real = a.targetActivity
                if (real != null) lista.add(ComponentName(a.packageName, real))
            }
        } catch (e: Exception) {
            Log.w(TAG, "no se pudieron listar los inicios: ${e.javaClass.simpleName}")
        }
        cacheInicios = lista
        cacheHora = ahora
        return lista
    }

    private fun excluido(paquete: String): Boolean =
        paquete == "android" ||
            paquete == "com.android.settings" ||
            paquete == "com.android.tv.settings" ||
            paquete.contains("setup") ||
            paquete.contains("provision")
}
