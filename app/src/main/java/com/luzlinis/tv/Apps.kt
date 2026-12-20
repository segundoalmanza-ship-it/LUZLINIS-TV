package com.luzlinis.tv

import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.util.concurrent.ConcurrentHashMap

/** Una aplicación instalada, lista para pintarse en la cuadrícula. */
@Immutable
data class AppEntry(
    /** Nombre del paquete: es único y sirve de clave en la lista. */
    val key: String,
    val component: ComponentName,
    val label: String,
    /** Banner 16:9 si la app lo trae; si no, su icono. */
    val image: ImageBitmap,
    val isBanner: Boolean,
    /** true si la app está pensada para TV (categoría LEANBACK_LAUNCHER). */
    val leanback: Boolean,
    /** true si viene instalada de fábrica con la TV (no se ofrece desinstalarla). */
    val esSistema: Boolean,
)

object AppLoader {
    // Tamaño base de las imágenes; en pantallas de 4K se hacen al doble para que no se vean borrosas.
    private const val BANNER_WIDTH = 320
    private const val BANNER_HEIGHT = 180
    private const val ICON_SIZE = 128

    // Los iconos son lo más lento de cargar: se guardan para no repetir el trabajo
    // cada vez que se vuelve al launcher.
    private val cache = ConcurrentHashMap<String, AppEntry>()

    /** Debe llamarse fuera del hilo principal. [escala] es 1 o 2 (ver [escalaImagenPara]). */
    fun load(pm: PackageManager, ownPackage: String, escala: Int = 1): List<AppEntry> {
        val seen = HashSet<String>()
        val result = ArrayList<AppEntry>()

        fun collect(category: String, leanback: Boolean) {
            val query = Intent(Intent.ACTION_MAIN).addCategory(category)
            for (info in pm.queryIntentActivities(query, 0)) {
                val activity = info.activityInfo ?: continue
                val pkg = activity.packageName
                // Una sola entrada por app (primero la versión para TV) y sin el propio launcher.
                if (pkg == ownPackage || !seen.add(pkg)) continue
                result.add(cache.getOrPut(pkg + "/" + activity.name + "@" + escala) { buildEntry(pm, info, leanback, escala) })
            }
        }

        collect(Intent.CATEGORY_LEANBACK_LAUNCHER, leanback = true)
        // Apps pensadas para móvil (instaladas a mano) que no se verían de otro modo.
        collect(Intent.CATEGORY_LAUNCHER, leanback = false)

        result.sortBy { it.label.lowercase() }
        return result
    }

    private fun buildEntry(pm: PackageManager, info: ResolveInfo, leanback: Boolean, escala: Int): AppEntry {
        val activity = info.activityInfo
        val label = info.loadLabel(pm)?.toString()?.takeIf { it.isNotBlank() } ?: activity.packageName

        val banner: Drawable? = if (leanback) runCatching { activity.loadBanner(pm) }.getOrNull() else null

        val image: ImageBitmap
        val isBanner: Boolean
        if (banner != null) {
            image = banner.render(BANNER_WIDTH * escala, BANNER_HEIGHT * escala).asImageBitmap()
            isBanner = true
        } else {
            val icon = runCatching { info.loadIcon(pm) }.getOrNull() ?: pm.defaultActivityIcon
            image = icon.render(ICON_SIZE * escala, ICON_SIZE * escala).asImageBitmap()
            isBanner = false
        }

        return AppEntry(
            key = activity.packageName,
            component = ComponentName(activity.packageName, activity.name),
            label = label,
            image = image,
            isBanner = isBanner,
            leanback = leanback,
            esSistema = (activity.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
        )
    }

    private fun Drawable.render(width: Int, height: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        setBounds(0, 0, width, height)
        draw(canvas)
        return bitmap
    }
}
