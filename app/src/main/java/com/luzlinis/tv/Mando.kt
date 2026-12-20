package com.luzlinis.tv

import android.util.Log
import android.view.KeyEvent
import androidx.compose.ui.focus.FocusRequester
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val TAG = "LuzMando"

/** Qué hace cada tecla del mando, en un solo sitio. */
internal object Mando {
    /** Tiempo que hay que mantener OK para abrir el menú de una app, si el mando no repite la tecla. */
    const val LARGA_MS = 650L

    fun esOk(codigo: Int): Boolean =
        codigo == KeyEvent.KEYCODE_DPAD_CENTER ||
            codigo == KeyEvent.KEYCODE_ENTER ||
            codigo == KeyEvent.KEYCODE_NUMPAD_ENTER

    /** Teclas que abren «opciones»: Menú y las parecidas que traen algunos mandos. */
    fun esOpciones(codigo: Int): Boolean =
        codigo == KeyEvent.KEYCODE_MENU ||
            codigo == KeyEvent.KEYCODE_INFO ||
            codigo == KeyEvent.KEYCODE_TV_CONTENTS_MENU ||
            codigo == KeyEvent.KEYCODE_TV_MEDIA_CONTEXT_MENU

    fun nombre(codigo: Int): String = KeyEvent.keyCodeToString(codigo).removePrefix("KEYCODE_")
}

/**
 * Evita un fallo típico de las TV: al mantener OK sobre una tarjeta se abre un panel, pero el dedo
 * sigue en el botón. Las repeticiones y el momento de soltar llegan entonces al panel, y el botón
 * que acaba de recibir el foco se activaba solo. Dentro de un panel, un OK solo cuenta si su pulsación
 * empezó dentro de ese panel.
 */
internal class FiltroOk(private val panel: String) {
    private var pulsado = false
    private var avisado = false

    /** true si el evento hay que descartarlo. */
    fun descartar(e: KeyEvent): Boolean {
        if (!Mando.esOk(e.keyCode)) return false
        return when (e.action) {
            KeyEvent.ACTION_DOWN ->
                if (e.repeatCount == 0) {
                    pulsado = true
                    avisado = false
                    false
                } else {
                    if (!pulsado) avisar("repeticion")
                    true
                }
            KeyEvent.ACTION_UP ->
                if (pulsado) {
                    pulsado = false
                    false
                } else {
                    avisar("soltar")
                    avisado = false
                    true
                }
            else -> false
        }
    }

    private fun avisar(tipo: String) {
        if (avisado) return
        avisado = true
        Log.i(TAG, "ok-sobrante panel=$panel tipo=$tipo")
    }
}

/**
 * Pulsación larga de OK sobre una tarjeta: abre el menú de esa app. Funciona de dos maneras, la que llegue antes:
 * con las repeticiones de la tecla que genera Android, o con un temporizador (hay mandos que no repiten).
 * También abre el menú la tecla Menú (y sus parecidas). Así, al soltar OK después de abrir el menú
 * no se abre además la app.
 */
internal class PulsacionLarga(
    private val alcance: CoroutineScope,
    private val abrir: () -> Unit,
) {
    private var cuenta: Job? = null
    private var pulsado = false
    private var abierto = false

    /** true si el evento se consume y no debe llegar a la tarjeta. */
    fun alEvento(e: KeyEvent): Boolean {
        if (Mando.esOpciones(e.keyCode)) {
            if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) {
                Log.i(TAG, "opciones tecla=${Mando.nombre(e.keyCode)}")
                abrir()
            }
            return true
        }
        if (!Mando.esOk(e.keyCode)) return false

        when (e.action) {
            KeyEvent.ACTION_DOWN -> {
                if (e.repeatCount == 0) {
                    cuenta?.cancel()
                    abierto = false
                    pulsado = true
                    cuenta = alcance.launch {
                        delay(Mando.LARGA_MS)
                        if (pulsado && !abierto) {
                            abierto = true
                            Log.i(TAG, "pulsacion-larga via=temporizador")
                            abrir()
                        }
                    }
                    // La tarjeta también ve esta pulsación: así un toque corto sigue abriendo la app al soltar.
                    return false
                }
                if (!abierto) {
                    abierto = true
                    cuenta?.cancel()
                    Log.i(TAG, "pulsacion-larga via=repeticion")
                    abrir()
                }
                return true
            }
            KeyEvent.ACTION_UP -> {
                cuenta?.cancel()
                pulsado = false
                if (abierto) {
                    abierto = false
                    return true
                }
                return false
            }
        }
        return false
    }

    /** El foco salió de la tarjeta: se olvida cualquier pulsación a medias. */
    fun cancelar() {
        cuenta?.cancel()
        cuenta = null
        pulsado = false
    }
}

/**
 * Recuerda qué tarjeta de app tuvo el foco por última vez y guarda un [FocusRequester] por app,
 * para poder devolverle el foco aunque la tarjeta cambie de sitio (favoritas, ocultas, mover).
 */
internal class GestorFoco {
    private val peticiones = HashMap<String, FocusRequester>()

    var ultimaClave: String? = null
    var ultimaPosicion: Int = 0

    /** Cuántas teclas se han pulsado en el inicio: sirve para no devolver el foco si la persona ya se ha movido. */
    var teclas: Int = 0

    fun de(clave: String): FocusRequester = peticiones.getOrPut(clave) { FocusRequester() }

    /** true si la tarjeta existe en pantalla y se le pudo pedir el foco. */
    fun pedir(clave: String): Boolean = runCatching { de(clave).requestFocus() }.isSuccess
}
