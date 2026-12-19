package com.luzlinis.tv

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor

/**
 * Paleta atardecer/neón (rosa, naranja, violeta, turquesa) sobre fondos oscuros.
 * Son solo colores: no se usa ningún logo ni elemento oficial de videojuegos.
 */
object LuzColors {
    val Pink = Color(0xFFFF4F9A)
    val Orange = Color(0xFFFF9A3C)

    val TextPrimary = Color(0xFFF5F5F7)
    val TextSecondary = Color(0xB3F5F5F7)

    /** Tarjeta de cada aplicación: casi opaca para que el texto se lea sobre cualquier fondo. */
    val Tile = Color(0xE60E0F17)
    val Button = Color(0x26FFFFFF)
    val ButtonFocused = Color(0x4DFFFFFF)

    /** Borde que se ve en el elemento que tiene el foco del mando. */
    val Accent: Brush = Brush.linearGradient(listOf(Pink, Orange))

    /** Borde invisible: mantiene el tamaño cuando el elemento no tiene el foco. */
    val NoBrush: Brush = SolidColor(Color.Transparent)
}

class LuzBackground(val name: String, val colors: List<Color>)

/** Fondos disponibles con el botón "Fondo". Son degradados: no cuestan nada de memoria. */
val LuzBackgrounds = listOf(
    LuzBackground(
        "Atardecer",
        listOf(Color(0xFF150A28), Color(0xFF3A1250), Color(0xFF8E2A6B), Color(0xFFE4486E)),
    ),
    LuzBackground(
        "Neón",
        listOf(Color(0xFF070B1E), Color(0xFF1B1550), Color(0xFF5A1F9E)),
    ),
    LuzBackground(
        "Océano",
        listOf(Color(0xFF04141F), Color(0xFF07404F), Color(0xFF0E8A86)),
    ),
    LuzBackground(
        "Noche",
        listOf(Color(0xFF090B10), Color(0xFF12151F)),
    ),
    LuzBackground(
        "Negro",
        listOf(Color(0xFF000000), Color(0xFF000000)),
    ),
)
