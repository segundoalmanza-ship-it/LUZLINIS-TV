package com.luzlinis.tv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Nombres que se buscan en la tienda de la TV con un solo botón. Son solo textos de búsqueda. */
private val BUSQUEDAS = listOf("YouTube", "Netflix", "Prime Video", "Disney+", "Spotify", "VLC")

/** Menú de una app: favorita, mover, ocultar, información y desinstalar. */
@Composable
internal fun PanelOpcionesApp(
    app: AppEntry,
    personalizar: PersonalizarApps,
    acciones: HomeAcciones,
    alCerrar: () -> Unit,
) {
    val primero = remember { FocusRequester() }
    val favorita = personalizar.esFavorita(app.key)
    val oculta = personalizar.esOculta(app.key)

    PanelBase(titulo = app.label, alAtras = alCerrar, ancho = 520.dp) {
        FocoInicial(primero)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BotonLuz(
                texto = if (favorita) "Quitar de favoritas" else "Añadir a favoritas",
                onClick = {
                    personalizar.alternarFavorita(app.key)
                    alCerrar()
                },
                modifier = Modifier.fillMaxWidth(),
                peticion = primero,
            )
            if (favorita) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BotonLuz("◀ Mover", { personalizar.mover(app.key, -1) }, Modifier.weight(1f))
                    BotonLuz("Mover ▶", { personalizar.mover(app.key, 1) }, Modifier.weight(1f))
                }
            }
            BotonLuz(
                texto = if (oculta) "Mostrar en el inicio" else "Ocultar del inicio",
                onClick = {
                    personalizar.alternarOculta(app.key)
                    alCerrar()
                },
                modifier = Modifier.fillMaxWidth(),
            )
            BotonLuz(
                texto = "Información de la app",
                onClick = {
                    alCerrar()
                    acciones.abrirInformacion(app)
                },
                modifier = Modifier.fillMaxWidth(),
            )
            if (!app.esSistema) {
                BotonLuz(
                    texto = "Desinstalar…",
                    onClick = {
                        alCerrar()
                        acciones.desinstalar(app)
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            BotonLuz("Cerrar", alCerrar, Modifier.fillMaxWidth())
        }
    }
}

/** «Mis apps»: descargar apps nuevas y cambiar cómo se ven las que ya tienes. */
@Composable
internal fun PanelMisApps(
    apps: List<AppEntry>,
    personalizar: PersonalizarApps,
    acciones: HomeAcciones,
    alElegirApp: (AppEntry) -> Unit,
    alCerrar: () -> Unit,
) {
    val primero = remember { FocusRequester() }

    PanelBase(titulo = "Mis apps", alAtras = alCerrar) {
        FocoInicial(primero)
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
        ) {
            item { Rotulo("Descargar apps nuevas") }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    BotonLuz("Abrir la tienda de apps", acciones.abrirTienda, peticion = primero)
                    BotonLuz("Instalar con Downloader", acciones.abrirDownloader)
                }
            }
            item {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        text = "Buscar:",
                        style = TextStyle(color = LuzColors.TextSecondary, fontSize = 14.sp),
                    )
                    for (nombre in BUSQUEDAS) {
                        BotonLuz(nombre, { acciones.buscarEnTienda(nombre) }, compacto = true)
                    }
                }
            }
            item {
                Spacer(Modifier.height(6.dp))
                Rotulo("Tus apps · pulsa OK sobre una para cambiarla")
            }
            items(apps, key = { it.key }) { app ->
                val nota = when {
                    personalizar.esFavorita(app.key) -> "★ Favorita"
                    personalizar.esOculta(app.key) -> "Oculta"
                    else -> ""
                }
                FilaLuz(
                    texto = app.label,
                    nota = nota,
                    onClick = { alElegirApp(app) },
                    icono = app.image,
                )
            }
            item {
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    BotonLuz("Quitar favoritas y ocultas", { personalizar.restablecer() }, compacto = true)
                    BotonLuz("Cerrar", alCerrar, compacto = true)
                }
            }
        }
    }
}

@Composable
private fun Rotulo(texto: String) {
    BasicText(
        text = texto.uppercase(),
        style = TextStyle(
            color = LuzColors.TextSecondary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.5.sp,
        ),
    )
}
