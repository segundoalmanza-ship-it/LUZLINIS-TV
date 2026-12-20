package com.luzlinis.tv

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private class TeclaPrueba(val id: String, val nombre: String, val codigos: Set<Int>)

private val FILA_DIRECCIONES = listOf(
    TeclaPrueba("arriba", "▲ Arriba", setOf(KeyEvent.KEYCODE_DPAD_UP)),
    TeclaPrueba("abajo", "▼ Abajo", setOf(KeyEvent.KEYCODE_DPAD_DOWN)),
    TeclaPrueba("izquierda", "◀ Izquierda", setOf(KeyEvent.KEYCODE_DPAD_LEFT)),
    TeclaPrueba("derecha", "Derecha ▶", setOf(KeyEvent.KEYCODE_DPAD_RIGHT)),
)

private val FILA_BOTONES = listOf(
    TeclaPrueba(
        "ok", "OK",
        setOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER),
    ),
    TeclaPrueba("okLargo", "OK mantenido", emptySet()),
    TeclaPrueba("atras", "Atrás", setOf(KeyEvent.KEYCODE_BACK)),
    TeclaPrueba(
        "menu", "Menú / Info",
        setOf(
            KeyEvent.KEYCODE_MENU,
            KeyEvent.KEYCODE_INFO,
            KeyEvent.KEYCODE_TV_CONTENTS_MENU,
            KeyEvent.KEYCODE_TV_MEDIA_CONTEXT_MENU,
        ),
    ),
)

private val FILA_CANALES = listOf(
    TeclaPrueba("canalMas", "Canal +", setOf(KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP)),
    TeclaPrueba("canalMenos", "Canal −", setOf(KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN)),
    TeclaPrueba(
        "play", "Play / Pausa",
        setOf(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE),
    ),
)

private val TODAS_LAS_TECLAS = FILA_DIRECCIONES + FILA_BOTONES + FILA_CANALES

/**
 * «Probar mando»: enseña qué botones de tu mando llegan de verdad a la TV. Cada botón que se pulsa se marca
 * en verde y abajo se lee el nombre y el código de la última tecla, para que se vea al momento si algún botón
 * no responde o manda un código raro. Atrás dos veces seguidas sale (y se cierra sola si nadie pulsa nada).
 */
@Composable
internal fun PanelProbarMando(alCerrar: () -> Unit) {
    val foco = remember { FocusRequester() }
    val alcance = rememberCoroutineScope()
    val hechas = remember { mutableStateMapOf<String, Boolean>() }
    var ultima by remember { mutableStateOf("Todavía no has pulsado nada") }
    var avisoAtras by remember { mutableStateOf(false) }
    var ultimoAtras by remember { mutableLongStateOf(0L) }
    var actividad by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val larga = remember { PulsacionLarga(alcance) { hechas["okLargo"] = true } }

    // Si nadie pulsa nada, el panel se cierra solo: la pantalla nunca se queda atrapada.
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000)
            if (System.currentTimeMillis() - actividad > 40_000L) {
                alCerrar()
                return@LaunchedEffect
            }
        }
    }

    // Atrás: la primera vez solo se anota; la segunda, en menos de 6 segundos, cierra el panel.
    val atras: () -> Unit = {
        val ahora = System.currentTimeMillis()
        actividad = ahora
        hechas["atras"] = true
        if (avisoAtras && ahora - ultimoAtras < 6_000L) {
            alCerrar()
        } else {
            avisoAtras = true
            ultimoAtras = ahora
            ultima = "Última tecla: BACK (código ${KeyEvent.KEYCODE_BACK})"
        }
    }

    val alTecla: (KeyEvent) -> Boolean = { n ->
        actividad = System.currentTimeMillis()
        if (n.action == KeyEvent.ACTION_DOWN) {
            if (n.keyCode == KeyEvent.KEYCODE_BACK) {
                if (n.repeatCount == 0) atras()
            } else {
                val repetida = if (n.repeatCount > 0) " · repetida ${n.repeatCount} veces" else ""
                ultima = "Última tecla: ${Mando.nombre(n.keyCode)} (código ${n.keyCode})$repetida"
                for (t in TODAS_LAS_TECLAS) {
                    if (n.keyCode in t.codigos) hechas[t.id] = true
                }
            }
        }
        if (Mando.esOk(n.keyCode)) larga.alEvento(n)
        true
    }

    PanelBase(titulo = "Probar el mando", alAtras = atras, alTecla = alTecla) {
        FocoInicial(foco)
        Column(modifier = Modifier.focusRequester(foco).focusable()) {
            BasicText(
                text = "Pulsa los botones de tu mando. Los que llegan a la TV se marcan en verde.",
                style = TextStyle(color = LuzColors.TextSecondary, fontSize = 15.sp),
            )
            Spacer(Modifier.height(14.dp))
            FilaFichas(FILA_DIRECCIONES, hechas)
            Spacer(Modifier.height(10.dp))
            FilaFichas(FILA_BOTONES, hechas)
            Spacer(Modifier.height(10.dp))
            FilaFichas(FILA_CANALES, hechas)
            Spacer(Modifier.height(16.dp))
            BasicText(
                text = ultima,
                maxLines = 2,
                style = TextStyle(color = LuzColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Medium),
            )
            Spacer(Modifier.height(8.dp))
            BasicText(
                text = if (avisoAtras) {
                    "Atrás llega bien. Púlsalo otra vez para salir."
                } else {
                    "Para salir, pulsa Atrás dos veces (se cierra sola si no pulsas nada en 40 segundos)."
                },
                style = TextStyle(color = LuzColors.TextSecondary, fontSize = 13.sp),
            )
            Spacer(Modifier.height(4.dp))
            BasicText(
                text = "Inicio, volumen y encendido los gestiona la TV: no pasan por aquí.",
                style = TextStyle(color = LuzColors.TextSecondary, fontSize = 12.sp),
            )
        }
    }
}

@Composable
private fun FilaFichas(teclas: List<TeclaPrueba>, hechas: Map<String, Boolean>) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        for (t in teclas) {
            val hecha = hechas[t.id] == true
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (hecha) Color(0x663DDC84) else LuzColors.Button)
                    .padding(vertical = 12.dp, horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    text = (if (hecha) "✓ " else "· ") + t.nombre,
                    maxLines = 1,
                    style = TextStyle(
                        color = LuzColors.TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                    ),
                )
            }
        }
    }
}
