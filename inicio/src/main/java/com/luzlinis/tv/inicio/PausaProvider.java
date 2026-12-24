package com.luzlinis.tv.inicio;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Process;
import android.util.Log;

/**
 * La puerta por la que LUZLINIS le pide una pausa al ayudante («Abrir el inicio original»): sin ella, el ayudante
 * volvería a abrir LUZLINIS al instante y no se podría ver el inicio de fábrica.
 *
 * Se usa un proveedor de contenido y no un aviso («broadcast») porque Android entrega los avisos solo a apps que ya
 * estén en marcha, y el ayudante puede estar parado. Solo contesta si quien llama lleva la misma firma que el ayudante
 * (es decir, es LUZLINIS); cualquier otra app recibe un «no». No guarda ni da ningún dato.
 */
public class PausaProvider extends ContentProvider {

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        Bundle respuesta = new Bundle();
        respuesta.putBoolean("ok", false);
        Context c = getContext();
        if (c == null || !"pausar".equals(method)) return respuesta;
        int firma = c.getPackageManager().checkSignatures(Binder.getCallingUid(), Process.myUid());
        if (firma != PackageManager.SIGNATURE_MATCH) {
            Log.w(Redireccion.TAG, "pausa rechazada: la pide una app con otra firma");
            return respuesta;
        }
        int minutos = extras != null ? extras.getInt("minutos", 5) : 5;
        if (minutos < 0) minutos = 0;
        if (minutos > 60) minutos = 60;
        Redireccion.pausar(c, minutos);
        respuesta.putBoolean("ok", true);
        return respuesta;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
