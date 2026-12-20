package com.luzlinis.tv

import android.content.Intent

/**
 * Solo para las pruebas automáticas en GitHub: con «adb shell am start --ei depuracion N» se quitan partes del panel
 * «Fondo» para averiguar cuál de ellas apaga el emulador de pruebas. Sin ese dato vale 0 y no cambia nada.
 *
 * Bits: 1 sin miniaturas de paisaje · 2 colores sin degradado · 4 sin efectos de foco · 8 sin etiquetas de accesibilidad ·
 * 16 velo oscuro como el de los demás paneles · 32 panel centrado · 64 panel casi vacío · 128 panel dentro de la
 * misma ventana (sin ventana flotante) · 256 sin las manchas de luz que se mueven por el fondo.
 */
internal object Depuracion {
    @Volatile
    var variante: Int = 0

    fun activa(bit: Int): Boolean = (variante and bit) != 0

    fun leer(intent: Intent?) {
        if (intent != null && intent.hasExtra("depuracion")) variante = intent.getIntExtra("depuracion", 0)
    }
}
