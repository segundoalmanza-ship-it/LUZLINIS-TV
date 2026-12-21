package com.luzlinis.tv

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

/**
 * Servicio opcional «Mantener inicio». Solo recibe un tipo de aviso: «se abrió otra pantalla»,
 * con el nombre de la app y de la pantalla. No puede leer el contenido de la pantalla
 * (ver res/xml/accessibility_inicio.xml) y no guarda ni envía nada.
 *
 * Cuando esa pantalla es el inicio de fábrica de la TV, abre LUZLINIS.
 */
class InicioFijoService : AccessibilityService() {

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val paquete = event.packageName?.toString() ?: return
        val clase = event.className?.toString() ?: return
        if (paquete == packageName) return
        if (Activacion.esInicioDeFabrica(this, paquete, clase)) {
            Activacion.redirigir(this)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        // Si llega a conectarse, Android no lo está bloqueando: se olvida el aviso de «sigue apagado».
        Activacion.servicioConectado(this)
    }

    override fun onInterrupt() {
        // Nada que interrumpir: el servicio no mantiene ningún proceso en marcha.
    }
}
