package com.luzlinis.tv

import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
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
 *  2. El servicio opcional «Mantener inicio» (Accesibilidad): cuando se abre el inicio de fábrica,
 *     abre LUZLINIS. Es el único truco que funciona en muchas TV con Google TV.
 */
object Activacion {
    private const val TAG = "LuzInicio"
    private const val PREFS = "luzlinis_inicio"
    private const val K_PENDIENTE = "pendiente"
    private const val K_DESDE = "pendiente_desde"
    private const val K_FALLOS = "fallos"
    private const val K_PAUSA = "pausa_hasta"
    private const val K_ULTIMO = "ultimo_intento"
    private const val K_RAFAGA_INICIO = "rafaga_inicio"
    private const val K_RAFAGA_N = "rafaga_n"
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

    /** true si el servicio «Mantener inicio» está activado en Accesibilidad. */
    fun servicioActivado(c: Context): Boolean = try {
        val cr = c.contentResolver
        val encendida = Settings.Secure.getInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 0) == 1
        val lista = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        val propio = ComponentName(c, InicioFijoService::class.java)
        encendida && lista != null && lista.split(':').any { ComponentName.unflattenFromString(it) == propio }
    } catch (e: Exception) {
        false
    }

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

    /** Lo llama el servicio al conectarse: si llegó a conectarse, Android no lo está bloqueando. */
    fun servicioConectado(c: Context) {
        prefs(c).edit().remove(K_INTENTO_SERVICIO).apply()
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

    /** La pantalla «Información de la app» de LUZLINIS (en algunas TV trae «Permitir ajustes restringidos»). */
    fun abrirAjustesDeLaApp(c: Context): Boolean =
        abrir(c, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${c.packageName}")))

    /** Abre el inicio de fábrica y deja el redireccionamiento en pausa unos minutos. */
    fun abrirInicioOriginal(c: Context, minutos: Int = 5): Boolean {
        val destino = iniciosDeFabrica(c, forzar = true).firstOrNull() ?: return false
        pausar(c, minutos)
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

    // ---------------------------------------------------------------- lo que usa el servicio

    /** LUZLINIS llegó a la pantalla: el último intento de redirección funcionó. */
    fun alReanudarLauncher(c: Context) {
        prefs(c).edit().putBoolean(K_PENDIENTE, false).putInt(K_FALLOS, 0).apply()
    }

    fun pausar(c: Context, minutos: Int) {
        prefs(c).edit().putLong(K_PAUSA, System.currentTimeMillis() + minutos * 60_000L).apply()
    }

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
                if (a.packageName == c.packageName || excluido(a.packageName)) continue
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

    fun esInicioDeFabrica(c: Context, paquete: String, clase: String): Boolean =
        iniciosDeFabrica(c).any { it.packageName == paquete && it.className == clase }

    private fun configuracionTerminada(c: Context): Boolean = try {
        Settings.Global.getInt(c.contentResolver, Settings.Global.DEVICE_PROVISIONED, 0) == 1 &&
            Settings.Secure.getInt(c.contentResolver, "user_setup_complete", 1) == 1
    } catch (e: Exception) {
        true
    }

    /**
     * Abre LUZLINIS en lugar del inicio de fábrica. Protecciones, para que el servicio no pueda
     * dejar la TV en un bucle: no actúa mientras se configura la TV, respeta las pausas,
     * ignora avisos repetidos y se detiene solo si los intentos no consiguen abrir LUZLINIS.
     */
    fun redirigir(c: Context): Boolean {
        val ahora = System.currentTimeMillis()
        val p = prefs(c)
        if (!configuracionTerminada(c)) return false
        if (ahora < p.getLong(K_PAUSA, 0L)) return false
        if (ahora - p.getLong(K_ULTIMO, 0L) < 700L) return false

        // Ráfaga: más de 6 redirecciones en 10 segundos es un bucle con el inicio de fábrica.
        var rafagaInicio = p.getLong(K_RAFAGA_INICIO, 0L)
        var rafaga = p.getInt(K_RAFAGA_N, 0)
        if (ahora - rafagaInicio > 10_000L) {
            rafagaInicio = ahora
            rafaga = 0
        }
        rafaga += 1

        // El intento anterior no llegó a abrir LUZLINIS: cuenta como fallo.
        var fallos = p.getInt(K_FALLOS, 0)
        if (p.getBoolean(K_PENDIENTE, false) && ahora - p.getLong(K_DESDE, 0L) < 20_000L) fallos += 1

        if (fallos >= 3 || rafaga > 6) {
            p.edit()
                .putInt(K_FALLOS, 0)
                .putInt(K_RAFAGA_N, 0)
                .putBoolean(K_PENDIENTE, false)
                .putLong(K_PAUSA, ahora + 10 * 60_000L)
                .apply()
            Log.w(TAG, "demasiados intentos seguidos: pausa de 10 minutos")
            return false
        }

        // Se guarda ANTES de lanzar, para que quede registrado aunque el sistema nos pare.
        p.edit()
            .putInt(K_FALLOS, fallos)
            .putInt(K_RAFAGA_N, rafaga)
            .putLong(K_RAFAGA_INICIO, rafagaInicio)
            .putBoolean(K_PENDIENTE, true)
            .putLong(K_DESDE, ahora)
            .putLong(K_ULTIMO, ahora)
            .commit()

        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_HOME)
            .setClassName(c.packageName, MainActivity::class.java.name)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return try {
            c.startActivity(intent)
            Log.i(TAG, "inicio de fábrica detectado: se abre LUZLINIS")
            true
        } catch (e: Exception) {
            Log.w(TAG, "no se pudo abrir LUZLINIS: ${e.javaClass.simpleName}")
            false
        }
    }
}
