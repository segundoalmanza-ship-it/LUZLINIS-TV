package com.luzlinis.tv

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// ------------------------------------------------------------------ «Fotos de Suiza»

/**
 * Las fotos reales de Suiza que vienen con la app, en una cuadrícula de dos columnas. Al pulsar OK sobre una se pone de
 * fondo al momento y el panel sigue abierto: es una franja a la derecha (como «Fondo») para ver cómo queda detrás.
 * Debajo del título van el nombre de la foto enfocada y su crédito (autor y licencia), que piden las licencias.
 */
@Composable
internal fun PanelSuiza(
    fondo: FondoElegido,
    oscurecido: Int,
    acciones: HomeAcciones,
    alVolver: () -> Unit,
) {
    val pantalla = LocalPantalla.current
    val fotos = Suiza.fotos
    // La foto puesta de fondo (o la primera) es donde empieza el mando, con una fila por encima a la vista.
    val actual = if (fondo.tipo == TipoFondo.SUIZA) fondo.indice.coerceIn(0, fotos.size - 1) else 0
    val peticion = remember { FocusRequester() }
    var enfocada by remember { mutableStateOf(actual) }
    val estado = rememberLazyGridState(initialFirstVisibleItemIndex = (actual - actual % 2 - 2).coerceAtLeast(0))
    val anchoPanel = minOf(420f, pantalla.anchoDp - 48f)

    PanelBase(
        titulo = "Fotos de Suiza",
        alAtras = alVolver,
        ancho = anchoPanel.dp,
        velo = Color(0x33000000),
        lateral = true,
    ) {
        FocoInicial(peticion, clave = actual)

        val foto = fotos[enfocada.coerceIn(0, fotos.size - 1)]
        // Alto fijo (nombre en una línea y crédito en dos como mucho): la cuadrícula de debajo no se mueve al cambiar de foto.
        Box(modifier = Modifier.fillMaxWidth().height(54.dp)) {
            Column {
                BasicText(
                    text = foto.etiqueta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = LuzColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium),
                )
                Spacer(Modifier.height(2.dp))
                BasicText(
                    text = foto.credito,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = LuzColors.TextSecondary, fontSize = 12.sp),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            state = estado,
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            itemsIndexed(fotos, key = { _, f -> f.archivo }) { i, f ->
                MiniaturaSuiza(
                    foto = f,
                    elegida = fondo.tipo == TipoFondo.SUIZA && fondo.indice == i,
                    peticion = if (i == actual) peticion else null,
                    alEnfocar = { enfocada = i },
                    onClick = { acciones.elegirFondo(FondoElegido(TipoFondo.SUIZA, i)) },
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BotonLuz(
                "Oscurecer: ${NIVELES_OSCURECIDO[oscurecido.coerceIn(0, NIVELES_OSCURECIDO.size - 1)]}",
                acciones.cambiarOscurecido,
                compacto = true,
            )
            BotonLuz("Volver", alVolver, compacto = true)
        }
    }
}

/** Una miniatura de la cuadrícula: crece al enfocarla, lleva un ✓ si es la elegida y dice su nombre (para los lectores de pantalla y las pruebas). */
@Composable
private fun MiniaturaSuiza(
    foto: FotoSuiza,
    elegida: Boolean,
    peticion: FocusRequester?,
    alEnfocar: () -> Unit,
    onClick: () -> Unit,
) {
    val contexto = LocalContext.current
    val imagen by produceState<ImageBitmap?>(null, foto.archivo) {
        value = withContext(Dispatchers.IO) { Suiza.miniatura(contexto, foto)?.asImageBitmap() }
    }
    var enfocado by remember { mutableStateOf(false) }
    val efecto = rememberEfectoFoco(enfocado, 1.06f)
    val forma = RoundedCornerShape(10.dp)
    val lista = imagen

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .zIndex(if (enfocado) 1f else 0f)
            .escalaYHalo(efecto, 10.dp, null)
            .clip(forma)
            .background(Color(0x22FFFFFF))
            .then(if (peticion != null) Modifier.focusRequester(peticion) else Modifier)
            .onFocusChanged {
                enfocado = it.isFocused
                if (it.isFocused) alEnfocar()
            }
            .semantics { contentDescription = foto.etiqueta }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .anilloYBrillo(efecto, 10.dp),
    ) {
        if (lista != null) {
            Image(bitmap = lista, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        if (elegida) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(5.dp)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF3DDC84)),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    text = "✓",
                    style = TextStyle(color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold),
                )
            }
        }
    }
}
