package com.luzlinis.tv

import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HomeScreen(
    apps: List<AppEntry>,
    loaded: Boolean,
    wallpaper: LuzBackground,
    homeTick: Int,
    onLaunch: (AppEntry) -> Unit,
    onNextBackground: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val gridState = rememberLazyGridState()
    val firstTile = remember { FocusRequester() }
    val hasApps = apps.isNotEmpty()

    // En una pantalla de inicio, "Atrás" no debe cerrarla.
    BackHandler { }

    // Foco inicial: en cuanto aparece la lista, el mando empieza en la primera app.
    LaunchedEffect(hasApps) {
        if (hasApps) {
            withFrameNanos { }
            runCatching { firstTile.requestFocus() }
        }
    }

    // Pulsar Inicio estando ya en el launcher: volver arriba y al primer elemento.
    LaunchedEffect(homeTick) {
        if (homeTick > 0) {
            gridState.scrollToItem(0)
            withFrameNanos { }
            runCatching { firstTile.requestFocus() }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(wallpaper.colors)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 48.dp, vertical = 32.dp),
        ) {
            Header(
                backgroundName = wallpaper.name,
                onNextBackground = onNextBackground,
                onOpenSettings = onOpenSettings,
            )
            Spacer(Modifier.height(20.dp))

            if (hasApps) {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Adaptive(minSize = 200.dp),
                    // Margen extra para que la tarjeta enfocada, al agrandarse, no se corte.
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    itemsIndexed(apps, key = { _, app -> app.key }) { index, app ->
                        AppTile(
                            app = app,
                            focusRequester = if (index == 0) firstTile else null,
                            onClick = { onLaunch(app) },
                        )
                    }
                }
            } else if (loaded) {
                BasicText(
                    text = "No encontré aplicaciones instaladas.",
                    style = TextStyle(color = LuzColors.TextSecondary, fontSize = 20.sp),
                )
            }
        }
    }
}

@Composable
private fun Header(
    backgroundName: String,
    onNextBackground: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            BasicText(
                text = "LUZLINIS",
                style = TextStyle(
                    color = LuzColors.TextPrimary,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 6.sp,
                ),
            )
            Spacer(Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .size(width = 56.dp, height = 4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(LuzColors.Accent),
            )
        }

        HeaderButton(text = "Fondo: $backgroundName", onClick = onNextBackground)
        Spacer(Modifier.width(16.dp))
        HeaderButton(text = "Ajustes", onClick = onOpenSettings)
        Spacer(Modifier.width(32.dp))
        Clock()
    }
}

@Composable
private fun HeaderButton(text: String, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.08f else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "buttonScale",
    )
    val shape = RoundedCornerShape(50)

    Box(
        modifier = Modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(if (focused) LuzColors.ButtonFocused else LuzColors.Button)
            .border(2.dp, if (focused) LuzColors.Accent else LuzColors.NoBrush, shape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 22.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = text,
            style = TextStyle(
                color = LuzColors.TextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
            ),
        )
    }
}

@Composable
private fun Clock() {
    val context = LocalContext.current
    val timeFormat = remember { DateFormat.getTimeFormat(context) }
    val dateFormat = remember {
        val pattern = DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEdMMM")
        SimpleDateFormat(pattern, Locale.getDefault())
    }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }

    // Se actualiza una vez por minuto, justo cuando cambia la hora.
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(60_000L - (now % 60_000L))
        }
    }

    Column(horizontalAlignment = Alignment.End) {
        BasicText(
            text = timeFormat.format(Date(now)),
            style = TextStyle(
                color = LuzColors.TextPrimary,
                fontSize = 28.sp,
                fontWeight = FontWeight.Light,
            ),
        )
        BasicText(
            text = dateFormat.format(Date(now)),
            style = TextStyle(color = LuzColors.TextSecondary, fontSize = 14.sp),
        )
    }
}

@Composable
private fun AppTile(
    app: AppEntry,
    focusRequester: FocusRequester?,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    // La animación se lee dentro de graphicsLayer: no obliga a recomponer la tarjeta en cada fotograma.
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.07f else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "tileScale",
    )
    val shape = RoundedCornerShape(14.dp)

    Box(
        modifier = Modifier
            .aspectRatio(16f / 9f)
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(LuzColors.Tile)
            .border(3.dp, if (focused) LuzColors.Accent else LuzColors.NoBrush, shape)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
    ) {
        if (app.isBanner) {
            Image(
                bitmap = app.image,
                contentDescription = app.label,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            if (focused) {
                BasicText(
                    text = app.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(
                        color = LuzColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Image(
                    bitmap = app.image,
                    contentDescription = null,
                    modifier = Modifier.size(56.dp),
                )
                Spacer(Modifier.height(6.dp))
                BasicText(
                    text = app.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(
                        color = LuzColors.TextPrimary,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
