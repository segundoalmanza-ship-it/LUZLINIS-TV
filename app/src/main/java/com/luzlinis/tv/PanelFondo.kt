package com.luzlinis.tv

import android.content.Context
import android.net.Uri
import android.os.Build
import android.view.WindowManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// ------------------------------------------------------------------ «Fondo»: colores, paisajes y tu foto

/**
 * Elegir el fondo de pantalla. Al pulsar OK sobre uno se aplica al momento y el panel sigue abierto: así se ve
 * cómo queda detrás. El panel es una franja a la derecha, a todo lo alto, para dejar libre el resto de la pantalla.
 */
@Composable
internal fun PanelFondo(
    fondo: FondoElegido,
    fotoGuardada: Boolean,
    oscurecido: Int,
    acciones: HomeAcciones,
    alElegirFoto: () -> Unit,
    alCerrar: () -> Unit,
) {
    val pantalla = LocalPantalla.current
    val paisajes = Paisaje.values()
    val peticionColores = remember { List(LuzBackgrounds.size) { FocusRequester() } }
    val peticionPaisajes = remember { List(paisajes.size) { FocusRequester() } }
    val peticionFoto = remember { FocusRequester() }
    var rotulo by remember { mutableStateOf(fondo.nombreLargo) }

    val inicial = when {
        fondo.tipo == TipoFondo.FOTO && fotoGuardada -> peticionFoto
        fondo.tipo == TipoFondo.PAISAJE -> peticionPaisajes[fondo.indice.coerceIn(0, paisajes.size - 1)]
        else -> peticionColores[(if (fondo.tipo == TipoFondo.COLOR) fondo.indice else 0).coerceIn(0, LuzBackgrounds.size - 1)]
    }

    // Los colores van de cinco en cinco y los paisajes de tres en tres, del ancho que quepa en la franja.
    val anchoPanel = minOf(420f, pantalla.anchoDp - 48f)
    val anchoUtil = anchoPanel - 40f
    val anchoColor = ((anchoUtil - 4 * 8f) / 5f).dp
    val anchoMini = ((anchoUtil - 2 * 8f) / 3f).dp

    PanelBase(
        titulo = "Fondo de pantalla",
        alAtras = alCerrar,
        ancho = anchoPanel.dp,
        velo = if (Depuracion.activa(16)) Color(0xCC05030D) else Color(0x33000000),
        lateral = !Depuracion.activa(32),
    ) {
        if (Depuracion.activa(64)) {
            // Solo para las pruebas (ver Depuracion): un panel con el título y el botón «Cerrar».
            val cerrar = remember { FocusRequester() }
            FocoInicial(cerrar)
            BotonLuz("Cerrar", alCerrar, peticion = cerrar, compacto = true)
            return@PanelBase
        }
        FocoInicial(inicial)

        Etiqueta("Colores")
        Spacer(Modifier.height(5.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (i in LuzBackgrounds.indices) {
                val este = FondoElegido(TipoFondo.COLOR, i)
                MiniaturaFondo(
                    nombre = este.nombreLargo,
                    elegida = fondo == este,
                    ancho = anchoColor,
                    peticion = peticionColores[i],
                    alEnfocar = { rotulo = it },
                    onClick = { acciones.elegirFondo(este) },
                    marca = 16.dp,
                ) {
                    Box(
                        modifier = Modifier.fillMaxSize().then(
                            if (Depuracion.activa(2)) Modifier.background(LuzBackgrounds[i].colors.first())
                            else Modifier.degradadoSuave(LuzBackgrounds[i].colors),
                        ),
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Etiqueta("Paisajes")
        Spacer(Modifier.height(5.dp))
        for (fila in 0 until 2) {
            if (fila > 0) Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (columna in 0 until 3) {
                    val i = fila * 3 + columna
                    if (i < paisajes.size) {
                        val este = FondoElegido(TipoFondo.PAISAJE, i)
                        MiniaturaFondo(
                            nombre = este.nombreLargo,
                            elegida = fondo == este,
                            ancho = anchoMini,
                            peticion = peticionPaisajes[i],
                            alEnfocar = { rotulo = it },
                            onClick = { acciones.elegirFondo(este) },
                        ) {
                            MiniaturaPaisaje(paisajes[i])
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Etiqueta("Tu foto")
        Spacer(Modifier.height(5.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (fotoGuardada) {
                val este = FondoElegido(TipoFondo.FOTO)
                MiniaturaFondo(
                    nombre = este.nombreLargo,
                    elegida = fondo == este,
                    ancho = anchoMini,
                    peticion = peticionFoto,
                    alEnfocar = { rotulo = it },
                    onClick = { acciones.elegirFondo(este) },
                ) {
                    MiniaturaMiFoto()
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BotonLuz("📷 Fotos de la TV o USB", alElegirFoto, compacto = true)
                BotonLuz("📁 Buscar en archivos", acciones.buscarFotoEnArchivos, compacto = true)
            }
        }

        Spacer(Modifier.height(10.dp))
        BasicText(
            text = rotulo,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(color = LuzColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium),
        )
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (fotoGuardada) BotonLuz("Quitar foto", acciones.quitarFoto, compacto = true)
            BotonLuz("Oscurecer: ${NIVELES_OSCURECIDO[oscurecido.coerceIn(0, NIVELES_OSCURECIDO.size - 1)]}", acciones.cambiarOscurecido, compacto = true)
            BotonLuz("Cerrar", alCerrar, compacto = true)
        }
    }
}

@Composable
private fun Etiqueta(texto: String) {
    BasicText(
        text = texto.uppercase(),
        style = TextStyle(
            color = LuzColors.TextSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.5.sp,
        ),
    )
}

/** Una miniatura del panel: crece al enfocarla, lleva un ✓ si es la elegida y dice su nombre al enfocarla. */
@Composable
private fun MiniaturaFondo(
    nombre: String,
    elegida: Boolean,
    ancho: Dp,
    alEnfocar: (String) -> Unit,
    onClick: () -> Unit,
    peticion: FocusRequester? = null,
    marca: Dp = 20.dp,
    contenido: @Composable BoxScope.() -> Unit,
) {
    var enfocado by remember { mutableStateOf(false) }
    val efecto = rememberEfectoFoco(enfocado, 1.07f)
    val forma = RoundedCornerShape(10.dp)

    Box(
        modifier = Modifier
            .width(ancho)
            .aspectRatio(16f / 9f)
            .then(if (Depuracion.activa(4)) Modifier else Modifier.zIndex(if (enfocado) 1f else 0f).escalaYHalo(efecto, 10.dp, null))
            .clip(forma)
            .background(Color(0x22FFFFFF))
            .then(if (peticion != null) Modifier.focusRequester(peticion) else Modifier)
            .onFocusChanged {
                enfocado = it.isFocused
                if (it.isFocused) alEnfocar(nombre)
            }
            // Para los lectores de pantalla y para las pruebas: cada miniatura dice cómo se llama.
            .then(if (Depuracion.activa(8)) Modifier else Modifier.semantics { contentDescription = nombre })
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .then(if (Depuracion.activa(4)) Modifier else Modifier.anilloYBrillo(efecto, 10.dp)),
    ) {
        contenido()
        if (elegida) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(if (marca < 20.dp) 3.dp else 5.dp)
                    .size(marca)
                    .clip(CircleShape)
                    .background(Color(0xFF3DDC84)),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    text = "✓",
                    style = TextStyle(color = Color.White, fontSize = if (marca < 20.dp) 10.sp else 13.sp, fontWeight = FontWeight.Bold),
                )
            }
        }
    }
}

@Composable
private fun MiniaturaPaisaje(paisaje: Paisaje) {
    if (Depuracion.activa(1)) {
        Box(modifier = Modifier.fillMaxSize().background(Color(0xFF3A2A5A)))
        return
    }
    val densidad = LocalDensity.current
    val ancho = with(densidad) { 132.dp.roundToPx() }
    val alto = with(densidad) { 75.dp.roundToPx() }
    val imagen by rememberImagenPaisaje(paisaje, ancho, alto, cachear = true)
    val lista = imagen
    if (lista != null) {
        Image(bitmap = lista, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

@Composable
private fun MiniaturaMiFoto() {
    val contexto = LocalContext.current
    val densidad = LocalDensity.current
    val ancho = with(densidad) { 132.dp.roundToPx() }
    val imagen by produceState<ImageBitmap?>(null) {
        value = withContext(Dispatchers.IO) { Fotos.cargar(contexto, ancho)?.asImageBitmap() }
    }
    val lista = imagen
    if (lista != null) {
        Image(bitmap = lista, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

// ------------------------------------------------------------------ elegir una foto de la TV o de un USB

/** Las fotos que hay en la TV y en los USB, en una cuadrícula. OK sobre una la pone de fondo. */
@Composable
internal fun PanelGaleria(
    alElegir: (Uri) -> Unit,
    alAtras: () -> Unit,
) {
    val contexto = LocalContext.current
    val fotos by produceState<List<FotoGaleria>?>(null) {
        value = withContext(Dispatchers.IO) { Fotos.listar(contexto) }
    }
    val primero = remember { FocusRequester() }
    val volver = remember { FocusRequester() }
    val lista = fotos

    PanelBase(titulo = "Elige una foto", alAtras = alAtras, ancho = 900.dp) {
        if (lista == null) {
            FocoInicial(volver)
            BasicText(
                text = "Buscando fotos en tu TV y en los USB…",
                style = TextStyle(color = LuzColors.TextSecondary, fontSize = 16.sp),
            )
        } else if (lista.isEmpty()) {
            FocoInicial(volver)
            BasicText(
                text = "No encontré fotos en esta TV ni en los USB conectados. Si tus fotos están en un USB, " +
                    "espera un momento a que la TV lo lea, o prueba «Buscar en archivos».",
                style = TextStyle(color = LuzColors.TextSecondary, fontSize = 16.sp),
            )
        } else {
            FocoInicial(primero, lista.size)
            BasicText(
                text = "Pulsa OK sobre una foto para ponerla de fondo",
                style = TextStyle(color = LuzColors.TextSecondary, fontSize = 14.sp),
            )
            Spacer(Modifier.height(8.dp))
            LazyVerticalGrid(
                columns = GridCells.Fixed(4),
                modifier = Modifier.fillMaxWidth().height(310.dp),
                contentPadding = PaddingValues(8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                itemsIndexed(lista, key = { _, foto -> foto.uri.toString() }) { i, foto ->
                    FotoDeGaleria(foto, if (i == 0) primero else null) { alElegir(foto.uri) }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        BotonLuz("Volver", alAtras, peticion = volver, compacto = true)
    }
}

@Composable
private fun FotoDeGaleria(foto: FotoGaleria, peticion: FocusRequester?, onClick: () -> Unit) {
    val contexto = LocalContext.current
    val densidad = LocalDensity.current
    val ancho = with(densidad) { 200.dp.roundToPx() }
    val alto = with(densidad) { 113.dp.roundToPx() }
    val imagen by produceState<ImageBitmap?>(null, foto.uri) {
        value = withContext(Dispatchers.IO) { Fotos.miniatura(contexto, foto.uri, ancho, alto)?.asImageBitmap() }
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
            .onFocusChanged { enfocado = it.isFocused }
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
    }
}

// ------------------------------------------------------------------ «Pantalla»: tamaño de la interfaz

/** Cuánto mide la pantalla de la TV y cómo de grande se dibuja la interfaz. Se puede cambiar con el mando. */
@Composable
internal fun PanelPantalla(
    tamano: TamanoInterfaz,
    alElegir: (TamanoInterfaz) -> Unit,
    alCerrar: () -> Unit,
) {
    val contexto = LocalContext.current
    val pantalla = LocalPantalla.current
    val fisica = remember { pantallaFisica(contexto) }
    val tamanos = TamanoInterfaz.values()
    val peticiones = remember { List(tamanos.size) { FocusRequester() } }

    PanelBase(titulo = "Pantalla y tamaño", alAtras = alCerrar, ancho = 820.dp) {
        FocoInicial(peticiones[tamano.ordinal])

        val ampliada = fisica != null && fisica.first > pantalla.anchoPx * 1.2f
        Dato("Pantalla de tu TV", if (fisica != null) "${fisica.first} × ${fisica.second} píxeles" else "no se pudo leer")
        Spacer(Modifier.height(4.dp))
        Dato(
            "La app se dibuja en",
            "${pantalla.anchoPx} × ${pantalla.altoPx} píxeles" + if (ampliada) " (la TV lo amplía)" else "",
        )
        Spacer(Modifier.height(4.dp))
        Dato("Ancho de diseño", "${pantalla.anchoDp} · ajuste ×${"%.2f".format(pantalla.factor)}")

        Spacer(Modifier.height(16.dp))
        Etiqueta("Tamaño de letras y tarjetas")
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for (t in tamanos) {
                BotonLuz(
                    texto = t.etiqueta,
                    onClick = { alElegir(t) },
                    peticion = peticiones[t.ordinal],
                    marcado = t == tamano,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        BasicText(
            text = "La interfaz se ajusta sola a la pantalla de tu TV. Si ves las letras pequeñas o grandes, " +
                "prueba otro tamaño: se aplica al momento.",
            style = TextStyle(color = LuzColors.TextSecondary, fontSize = 14.sp),
        )
        Spacer(Modifier.height(12.dp))
        BotonLuz("Cerrar", alCerrar, compacto = true)
    }
}

@Composable
private fun Dato(nombre: String, valor: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        BasicText(text = "$nombre:", style = TextStyle(color = LuzColors.TextSecondary, fontSize = 15.sp))
        BasicText(
            text = valor,
            style = TextStyle(color = LuzColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium),
        )
    }
}

/** Píxeles reales del panel de la TV (la app puede dibujar en menos y que la TV lo amplíe). */
@Suppress("DEPRECATION")
private fun pantallaFisica(contexto: Context): Pair<Int, Int>? = try {
    if (Build.VERSION.SDK_INT >= 23) {
        val ventana = contexto.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val modo = ventana.defaultDisplay.mode
        modo.physicalWidth to modo.physicalHeight
    } else {
        null
    }
} catch (e: Exception) {
    null
}
