package com.luzlinis.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val VERDE_ACT = Color(0xFF3DDC84)
private val AMBAR_ACT = Color(0xFFFFB020)

/**
 * Apartado «Actualizar»: busca la última versión de LUZLINIS en GitHub y, si es más nueva, la instala encima
 * de la que ya está (sin desinstalar ni volver a bajarla con Downloader). Ver [Actualizador].
 */
@Composable
internal fun PanelActualizar(
    refresco: Int,
    alCerrar: () -> Unit,
) {
    val contexto = LocalContext.current
    val estado = Actualizador.estado
    val progreso = Actualizador.progreso
    // Se vuelve a mirar al regresar de Ajustes (resumeTick), por si la persona acaba de dar el permiso.
    val puedeInstalar = remember(refresco, estado.fase) { Actualizador.puedeInstalar(contexto) }
    var nota by remember { mutableStateOf("") }
    val primero = remember { FocusRequester() }

    // Al abrir el apartado se busca la última versión (si ya había una lista para instalar, se conserva).
    LaunchedEffect(Unit) { Actualizador.alAbrirPanel(contexto) }

    PanelBase(titulo = "Actualizar LUZLINIS", alAtras = alCerrar) {
        // Dentro del panel: así el botón ya existe cuando se pide el foco. Si cambian los botones, se pide de nuevo.
        FocoInicial(primero, clave = Pair(estado.fase, puedeInstalar))
        val instalada = estado.versionInstalada.ifEmpty { "?" }

        when (estado.fase) {
            FaseActualizacion.REPOSO, FaseActualizacion.COMPROBANDO -> {
                FilaEstadoAct(
                    LuzColors.Pink,
                    if (progreso in 0..99) "Buscando la última versión… $progreso %" else "Buscando la última versión…",
                )
                Spacer(Modifier.height(6.dp))
                TextoAct("Tu versión: $instalada", 15)
                Spacer(Modifier.height(12.dp))
                TextoAct(
                    "LUZLINIS baja la última versión de su página en GitHub y, si es más nueva, se instala encima de esta: " +
                        "sin desinstalar nada y sin usar Downloader.",
                )
                Spacer(Modifier.height(16.dp))
                BotonLuz("Cerrar", alCerrar, peticion = primero)
            }

            FaseActualizacion.AL_DIA -> {
                FilaEstadoAct(VERDE_ACT, "Ya tienes la última versión ($instalada)")
                Spacer(Modifier.height(12.dp))
                TextoAct(
                    "Cuando se publique una versión nueva, entra otra vez en este apartado: la busca al abrirse. " +
                        "LUZLINIS no mira por su cuenta: solo busca cuando abres este apartado.",
                )
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    BotonLuz("Buscar otra vez", { Actualizador.comprobar(contexto) }, peticion = primero)
                    BotonLuz("Cerrar", alCerrar)
                }
            }

            FaseActualizacion.HAY_NUEVA -> {
                FilaEstadoAct(AMBAR_ACT, "Hay una versión nueva: ${estado.versionNueva} (tienes la $instalada)")
                if (estado.mensaje.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    TextoAct(estado.mensaje, 14, LuzColors.TextPrimary)
                }
                Spacer(Modifier.height(10.dp))
                TextoAct(
                    "Se instala encima de esta: no hace falta desinstalar ni bajarla con Downloader, y se conservan tus ajustes, " +
                        "favoritas y fondos. Android te pedirá que confirmes. Al terminar, pulsa «Abrir» o entra otra vez en LUZLINIS.",
                )
                if (!puedeInstalar) {
                    Spacer(Modifier.height(10.dp))
                    TextoAct("Primero Android necesita tu permiso para que LUZLINIS instale apps (se da una sola vez):", 14, LuzColors.TextPrimary)
                    Spacer(Modifier.height(4.dp))
                    PasoAct("1", "Pulsa «1 · Dar permiso», busca «LUZLINIS» y activa «Permitir de esta fuente».")
                    PasoAct("2", "Vuelve atrás y pulsa «2 · Instalar ahora».")
                }
                if (nota.isNotEmpty() && !puedeInstalar) {
                    Spacer(Modifier.height(4.dp))
                    TextoAct(nota, 13)
                }
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (puedeInstalar) {
                        BotonLuz("Instalar ahora", { Actualizador.instalar(contexto) }, peticion = primero)
                    } else {
                        BotonLuz(
                            "1 · Dar permiso",
                            {
                                nota = if (Actualizador.abrirPermiso(contexto)) {
                                    "Busca «LUZLINIS» en la lista, pulsa OK para permitirlo y vuelve atrás."
                                } else {
                                    "Esta TV no abre esa pantalla desde aquí. Ve a Ajustes, Preferencias del dispositivo, " +
                                        "Seguridad y restricciones, Orígenes desconocidos, y activa LUZLINIS."
                                }
                            },
                            peticion = primero,
                        )
                        BotonLuz("2 · Instalar ahora", { Actualizador.instalar(contexto) })
                    }
                    BotonLuz("Cerrar", alCerrar)
                }
            }

            FaseActualizacion.INSTALANDO -> {
                FilaEstadoAct(LuzColors.Pink, "Instalando… sigue los pasos de Android")
                Spacer(Modifier.height(10.dp))
                TextoAct(
                    "Cuando Android pregunte, elige «Instalar» o «Actualizar». LUZLINIS se cierra al actualizarse: cuando termine, " +
                        "pulsa «Abrir» para volver a entrar. Si no sale ninguna ventana, pulsa «Reintentar».",
                )
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    BotonLuz("Cerrar", alCerrar, peticion = primero)
                    BotonLuz("Reintentar", { Actualizador.instalar(contexto) })
                }
            }

            FaseActualizacion.ERROR -> {
                FilaEstadoAct(AMBAR_ACT, estado.mensaje.ifEmpty { "No se pudo comprobar la actualización." })
                Spacer(Modifier.height(10.dp))
                TextoAct(
                    "Comprueba que la TV tiene internet y vuelve a intentarlo. Si sigue sin ir, puedes bajar la versión nueva " +
                        "con Downloader, como la primera vez: se instala encima igual.",
                )
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    BotonLuz("Reintentar", { Actualizador.comprobar(contexto) }, peticion = primero)
                    BotonLuz("Cerrar", alCerrar)
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        TextoAct(
            "Solo se descarga de GitHub (segundoalmanza-ship-it/LUZLINIS-TV) y nada se instala sin que lo confirmes en Android.",
            12,
        )
    }
}

@Composable
private fun FilaEstadoAct(color: Color, texto: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(12.dp)
                .clip(RoundedCornerShape(50))
                .background(color),
        )
        Spacer(Modifier.width(10.dp))
        BasicText(
            text = texto,
            modifier = Modifier.weight(1f),
            style = TextStyle(color = LuzColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Medium),
        )
    }
}

@Composable
private fun TextoAct(texto: String, tamano: Int = 14, color: Color = LuzColors.TextSecondary) {
    BasicText(text = texto, style = TextStyle(color = color, fontSize = tamano.sp))
}

@Composable
private fun PasoAct(numero: String, texto: String) {
    Row(modifier = Modifier.padding(vertical = 3.dp)) {
        BasicText(
            text = numero,
            modifier = Modifier.width(26.dp),
            style = TextStyle(color = LuzColors.Pink, fontSize = 18.sp, fontWeight = FontWeight.Bold),
        )
        BasicText(
            text = texto,
            modifier = Modifier.weight(1f),
            style = TextStyle(color = LuzColors.TextPrimary, fontSize = 15.sp),
        )
    }
}
