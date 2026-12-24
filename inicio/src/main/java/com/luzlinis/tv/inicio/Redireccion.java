package com.luzlinis.tv.inicio;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/**
 * Lo que hace el ayudante: cuando la TV abre su pantalla de inicio de fábrica, abre LUZLINIS en su lugar.
 *
 * Protecciones, para que el servicio no pueda dejar la TV en un bucle: no actúa mientras se configura la TV,
 * respeta las pausas que pide LUZLINIS, ignora avisos repetidos y se detiene solo (diez minutos) si los intentos
 * no consiguen abrir LUZLINIS.
 *
 * Es la misma lógica que antes llevaba LUZLINIS dentro (Activacion.kt), pasada a este ayudante.
 */
final class Redireccion {
    static final String TAG = "LuzInicio";

    /** La app a la que se vuelve. */
    static final String LUZLINIS = "com.luzlinis.tv";
    private static final String PANTALLA_LUZLINIS = "com.luzlinis.tv.MainActivity";

    private static final String PREFS = "luzlinis_inicio";
    private static final String K_PENDIENTE = "pendiente";
    private static final String K_DESDE = "pendiente_desde";
    private static final String K_FALLOS = "fallos";
    private static final String K_PAUSA = "pausa_hasta";
    private static final String K_ULTIMO = "ultimo_intento";
    private static final String K_RAFAGA_INICIO = "rafaga_inicio";
    private static final String K_RAFAGA_N = "rafaga_n";

    private static List<ComponentName> cacheInicios = new ArrayList<ComponentName>();
    private static long cacheHora = 0L;

    private Redireccion() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ---------------------------------------------------------------- lo que avisa el servicio

    static void alConectarse(Context c) {
        Log.i(TAG, "ayudante conectado: vigila qué pantalla se abre");
    }

    /** Se abrió una pantalla: si es el inicio de fábrica, se abre LUZLINIS; si es LUZLINIS, el último intento funcionó. */
    static void alCambiarPantalla(Context c, String paquete, String clase) {
        if (LUZLINIS.equals(paquete)) {
            SharedPreferences p = prefs(c);
            if (p.getBoolean(K_PENDIENTE, false) || p.getInt(K_FALLOS, 0) != 0) {
                p.edit().putBoolean(K_PENDIENTE, false).putInt(K_FALLOS, 0).apply();
            }
            return;
        }
        if (c.getPackageName().equals(paquete)) return;
        if (esInicioDeFabrica(c, paquete, clase)) redirigir(c);
    }

    // ---------------------------------------------------------------- pausa (la pide LUZLINIS)

    /** Deja el redireccionamiento en pausa unos minutos (para poder abrir el inicio de fábrica). */
    static void pausar(Context c, int minutos) {
        long hasta = System.currentTimeMillis() + minutos * 60000L;
        prefs(c).edit().putLong(K_PAUSA, hasta).commit();
        Log.i(TAG, "pausa de " + minutos + " minutos");
    }

    // ---------------------------------------------------------------- inicios de fábrica

    /** Pantallas de inicio instaladas que no son LUZLINIS ni de configuración. */
    @SuppressWarnings("deprecation")
    static synchronized List<ComponentName> iniciosDeFabrica(Context c) {
        long ahora = SystemClock.elapsedRealtime();
        if (cacheHora != 0L && ahora - cacheHora < 60000L) return cacheInicios;
        List<ComponentName> lista = new ArrayList<ComponentName>();
        try {
            Intent consulta = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            List<ResolveInfo> encontradas = c.getPackageManager().queryIntentActivities(consulta, 0);
            for (ResolveInfo r : encontradas) {
                ActivityInfo a = r.activityInfo;
                if (a == null) continue;
                if (a.packageName.equals(c.getPackageName()) || a.packageName.equals(LUZLINIS) || excluido(a.packageName)) continue;
                lista.add(new ComponentName(a.packageName, a.name));
                if (a.targetActivity != null) lista.add(new ComponentName(a.packageName, a.targetActivity));
            }
        } catch (Exception e) {
            Log.w(TAG, "no se pudieron listar los inicios: " + e.getClass().getSimpleName());
        }
        cacheInicios = lista;
        cacheHora = ahora;
        return lista;
    }

    private static boolean excluido(String paquete) {
        return paquete.equals("android")
                || paquete.equals("com.android.settings")
                || paquete.equals("com.android.tv.settings")
                || paquete.contains("setup")
                || paquete.contains("provision");
    }

    private static boolean esInicioDeFabrica(Context c, String paquete, String clase) {
        for (ComponentName inicio : iniciosDeFabrica(c)) {
            if (inicio.getPackageName().equals(paquete) && inicio.getClassName().equals(clase)) return true;
        }
        return false;
    }

    private static boolean configuracionTerminada(Context c) {
        try {
            return Settings.Global.getInt(c.getContentResolver(), Settings.Global.DEVICE_PROVISIONED, 0) == 1
                    && Settings.Secure.getInt(c.getContentResolver(), "user_setup_complete", 1) == 1;
        } catch (Exception e) {
            return true;
        }
    }

    private static boolean luzlinisInstalado(Context c) {
        try {
            c.getPackageManager().getPackageInfo(LUZLINIS, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        } catch (Exception e) {
            return true; // si no se puede saber, se intenta igualmente
        }
    }

    // ---------------------------------------------------------------- abrir LUZLINIS

    static boolean redirigir(Context c) {
        long ahora = System.currentTimeMillis();
        SharedPreferences p = prefs(c);
        if (!configuracionTerminada(c)) return false;
        if (ahora < p.getLong(K_PAUSA, 0L)) return false;
        if (ahora - p.getLong(K_ULTIMO, 0L) < 700L) return false;
        if (!luzlinisInstalado(c)) {
            Log.w(TAG, "LUZLINIS no está instalado: no hay a dónde volver");
            return false;
        }

        // Ráfaga: más de 6 redirecciones en 10 segundos es un bucle con el inicio de fábrica.
        long rafagaInicio = p.getLong(K_RAFAGA_INICIO, 0L);
        int rafaga = p.getInt(K_RAFAGA_N, 0);
        if (ahora - rafagaInicio > 10000L) {
            rafagaInicio = ahora;
            rafaga = 0;
        }
        rafaga += 1;

        // El intento anterior no llegó a abrir LUZLINIS: cuenta como fallo.
        int fallos = p.getInt(K_FALLOS, 0);
        if (p.getBoolean(K_PENDIENTE, false) && ahora - p.getLong(K_DESDE, 0L) < 20000L) fallos += 1;

        if (fallos >= 3 || rafaga > 6) {
            p.edit()
                    .putInt(K_FALLOS, 0)
                    .putInt(K_RAFAGA_N, 0)
                    .putBoolean(K_PENDIENTE, false)
                    .putLong(K_PAUSA, ahora + 10 * 60000L)
                    .apply();
            Log.w(TAG, "demasiados intentos seguidos: pausa de 10 minutos");
            return false;
        }

        // Se guarda ANTES de lanzar, para que quede registrado aunque el sistema nos pare.
        p.edit()
                .putInt(K_FALLOS, fallos)
                .putInt(K_RAFAGA_N, rafaga)
                .putLong(K_RAFAGA_INICIO, rafagaInicio)
                .putBoolean(K_PENDIENTE, true)
                .putLong(K_DESDE, ahora)
                .putLong(K_ULTIMO, ahora)
                .commit();

        Intent intento = new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_HOME)
                .setClassName(LUZLINIS, PANTALLA_LUZLINIS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            c.startActivity(intento);
            Log.i(TAG, "inicio de fábrica detectado: se abre LUZLINIS");
            return true;
        } catch (Exception e) {
            Log.w(TAG, "no se pudo abrir LUZLINIS: " + e.getClass().getSimpleName());
            return false;
        }
    }
}
