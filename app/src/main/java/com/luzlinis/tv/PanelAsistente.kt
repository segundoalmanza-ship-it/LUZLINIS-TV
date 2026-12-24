package com.luzlinis.tv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Lo que se enseña cuando ningún intento de abrir el asistente se vio: qué hacer y qué se probó (sirve para ayudar a arreglarlo). */
@Composable
internal fun PanelAsistente(
    lineas: List<String>,
    alReintentar: () -> Unit,
    alCerrar: () -> Unit,
) {
    val primero = remember { FocusRequester() }
    PanelBase(titulo = "Gemini · asistente de voz", alAtras = alCerrar) {
        FocoInicial(primero)
        BasicText(
            text = "Esta TV no me deja abrir el asistente desde aquí. Pulsa el botón del micrófono de tu mando y habla: " +
                "es la forma que tu TV reserva para llamar a Gemini o al Asistente de Google.",
            style = TextStyle(color = LuzColors.TextPrimary, fontSize = 16.sp),
        )
        Spacer(Modifier.height(10.dp))
        BasicText(
            text = "Lo que probé:",
            style = TextStyle(color = LuzColors.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Bold),
        )
        for (linea in lineas) {
            BasicText(
                text = "· $linea",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = LuzColors.TextSecondary, fontSize = 12.sp),
            )
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BotonLuz("Probar otra vez", alReintentar, peticion = primero)
            BotonLuz("Cerrar", alCerrar)
        }
    }
}
