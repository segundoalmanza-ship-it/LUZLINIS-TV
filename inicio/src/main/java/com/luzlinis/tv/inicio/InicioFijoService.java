package com.luzlinis.tv.inicio;

import android.accessibilityservice.AccessibilityService;
import android.view.accessibility.AccessibilityEvent;

/**
 * Servicio «Mantener inicio». Solo recibe un tipo de aviso: «se abrió otra pantalla», con el nombre de la app y
 * de la pantalla. No puede leer el contenido de la pantalla (ver res/xml/accessibility_inicio.xml) y no guarda ni
 * envía nada.
 *
 * Cuando esa pantalla es el inicio de fábrica de la TV, abre LUZLINIS (ver {@link Redireccion}).
 */
public class InicioFijoService extends AccessibilityService {

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        CharSequence paquete = event.getPackageName();
        CharSequence clase = event.getClassName();
        if (paquete == null || clase == null) return;
        Redireccion.alCambiarPantalla(this, paquete.toString(), clase.toString());
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        Redireccion.alConectarse(this);
    }

    @Override
    public void onInterrupt() {
        // Nada que interrumpir: el servicio no mantiene ningún proceso en marcha.
    }
}
