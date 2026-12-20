package com.luzlinis.tv

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Fondos de paisaje dibujados por la propia app: no hay fotos que descargar ni que guardar, y como son
 * dibujos (no imágenes) se ven igual de nítidos en una pantalla Full HD que en una 4K de 75".
 * Todos los degradados se pintan con «dither» (puntitos casi invisibles) para que no se vean bandas.
 */
internal enum class Paisaje(val etiqueta: String, val corto: String) {
    MONTANAS("Montañas al atardecer", "Montañas"),
    LAGO("Lago al amanecer", "Lago"),
    BOSQUE("Bosque con niebla", "Bosque"),
    AURORA("Aurora boreal", "Aurora"),
    PLAYA("Playa al atardecer", "Playa"),
    DUNAS("Dunas con luna", "Dunas"),
    ;

    companion object {
        fun deIndice(indice: Int): Paisaje = values().getOrElse(indice) { MONTANAS }
    }
}

/** Miniaturas ya dibujadas (son pequeñas): al volver a abrir el panel «Fondo» aparecen al instante. */
private val miniaturas = ConcurrentHashMap<String, ImageBitmap>()

/**
 * Dibuja el paisaje en una imagen del tamaño pedido. Es trabajo de procesador: se llama siempre fuera del hilo
 * principal. Luego la pantalla solo tiene que pintar esa imagen, que cuesta casi nada en cada fotograma.
 */
internal fun crearImagenPaisaje(paisaje: Paisaje, ancho: Int, alto: Int): Bitmap {
    val imagen = Bitmap.createBitmap(ancho.coerceAtLeast(2), alto.coerceAtLeast(2), Bitmap.Config.ARGB_8888)
    dibujarPaisaje(Canvas(imagen), paisaje, imagen.width.toFloat(), imagen.height.toFloat())
    imagen.setHasAlpha(false)
    return imagen
}

/**
 * El paisaje como imagen, dibujada en segundo plano. Mientras se prepara vale null (o la imagen anterior, si solo
 * cambió el paisaje o el tamaño). Con [cachear] se guarda para la próxima vez (solo para miniaturas).
 */
@Composable
internal fun rememberImagenPaisaje(paisaje: Paisaje, ancho: Int, alto: Int, cachear: Boolean): State<ImageBitmap?> {
    val clave = "${paisaje.ordinal}@${ancho}x$alto"
    return produceState<ImageBitmap?>(if (cachear) miniaturas[clave] else null, clave) {
        val guardada = if (cachear) miniaturas[clave] else null
        val imagen = guardada ?: withContext(Dispatchers.Default) {
            crearImagenPaisaje(paisaje, ancho, alto).asImageBitmap()
        }
        if (cachear) miniaturas[clave] = imagen
        value = imagen
    }
}

internal fun dibujarPaisaje(c: Canvas, paisaje: Paisaje, w: Float, h: Float) {
    if (w < 2f || h < 2f) return
    val d = Pincel(c, w, h)
    when (paisaje) {
        Paisaje.MONTANAS -> montanas(d)
        Paisaje.LAGO -> lago(d)
        Paisaje.BOSQUE -> bosque(d)
        Paisaje.AURORA -> aurora(d)
        Paisaje.PLAYA -> playa(d)
        Paisaje.DUNAS -> dunas(d)
    }
}

// ------------------------------------------------------------------ azar y ruido (siempre el mismo dibujo)

private fun azar(i: Int, s: Int): Float {
    var x = i * 374761393 + s * 668265263
    x = (x xor (x ushr 13)) * 1274126177
    x = x xor (x ushr 16)
    return (x and 0x7FFFFFFF) / 2147483647f
}

private class Azar(private val semilla: Int) {
    private var n = 0
    fun f(): Float = azar(n++, semilla)
}

private fun ruido(x: Float, s: Int): Float {
    val i = floor(x).toInt()
    val f = x - i
    val u = f * f * (3f - 2f * f)
    return azar(i, s) * (1f - u) + azar(i + 1, s) * u
}

private fun fbm(x: Float, s: Int, octavas: Int): Float {
    var amp = 1f
    var tot = 0f
    var norm = 0f
    var fr = 1f
    for (o in 0 until octavas) {
        tot += amp * ruido(x * fr, s + o * 131)
        norm += amp
        amp *= 0.5f
        fr *= 2f
    }
    return tot / norm
}

// ------------------------------------------------------------------ colores

/** Color opaco a partir de 0xRRGGBB. */
private fun rgb(v: Int): Int = v or (0xFF shl 24)

/** Mismo color con otra transparencia (a de 0 a 1): los degradados con transparencia no cambian de tono. */
private fun conAlfa(color: Int, a: Float): Int = ((a.coerceIn(0f, 1f) * 255f + 0.5f).toInt() shl 24) or (color and 0xFFFFFF)

private fun argb(alfa: Int, v: Int): Int = (alfa shl 24) or v

// ------------------------------------------------------------------ pincel

private class Capa(
    val base: Float,
    val amp: Float,
    val esc: Float,
    val semilla: Int,
    val arriba: Int,
    val abajo: Int,
    val agudeza: Float,
)

private class Pincel(val c: Canvas, val w: Float, val h: Float) {
    val paso = max(1.5f, w / 640f)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { isDither = true }
    private val ruta = Path()

    private fun colores(paradas: Array<out Pair<Float, Int>>) = IntArray(paradas.size) { paradas[it].second }
    private fun posiciones(paradas: Array<out Pair<Float, Int>>) = FloatArray(paradas.size) { paradas[it].first }

    private fun relleno(color: Int) {
        p.style = Paint.Style.FILL
        p.shader = null
        p.color = color
    }

    private fun rellenoConShader(shader: Shader) {
        p.style = Paint.Style.FILL
        p.shader = shader
    }

    fun rectV(y0: Float, y1: Float, vararg paradas: Pair<Float, Int>) {
        rellenoConShader(LinearGradient(0f, y0, 0f, y1, colores(paradas), posiciones(paradas), Shader.TileMode.CLAMP))
        c.drawRect(0f, y0, w, y1, p)
        p.shader = null
    }

    fun rect(x0: Float, y0: Float, x1: Float, y1: Float, color: Int) {
        relleno(color)
        c.drawRect(x0, y0, x1, y1, p)
    }

    fun disco(cx: Float, cy: Float, r: Float, color: Int) {
        relleno(color)
        c.drawCircle(cx, cy, r, p)
    }

    /** Halo suave: el mismo color, la transparencia baja sin escalones. */
    fun resplandor(cx: Float, cy: Float, r: Float, color: Int, a: Float) {
        rellenoConShader(
            RadialGradient(
                cx, cy, r,
                intArrayOf(conAlfa(color, a), conAlfa(color, a * 0.62f), conAlfa(color, a * 0.22f), conAlfa(color, a * 0.06f), conAlfa(color, 0f)),
                floatArrayOf(0f, 0.25f, 0.55f, 0.80f, 1f),
                Shader.TileMode.CLAMP,
            ),
        )
        c.drawCircle(cx, cy, r, p)
        p.shader = null
    }

    /** Nube alargada de bordes suaves. */
    fun elipseSuave(cx: Float, cy: Float, rx: Float, ry: Float, color: Int, a: Float) {
        c.save()
        c.translate(cx, cy)
        c.scale(rx, ry)
        rellenoConShader(
            RadialGradient(
                0f, 0f, 1f,
                intArrayOf(conAlfa(color, a), conAlfa(color, a * 0.6f), conAlfa(color, a * 0.15f), conAlfa(color, 0f)),
                floatArrayOf(0f, 0.45f, 0.8f, 1f),
                Shader.TileMode.CLAMP,
            ),
        )
        c.drawCircle(0f, 0f, 1f, p)
        p.shader = null
        c.restore()
    }

    /** Franja horizontal que aparece y se desvanece (niebla, resplandor del horizonte). */
    fun banda(y0: Float, y1: Float, color: Int, a: Float, pico: Float) {
        rectV(y0, y1, 0f to conAlfa(color, 0f), pico to conAlfa(color, a), 1f to conAlfa(color, 0f))
    }

    /** Altura de la cresta [pts] en la posición [x]. */
    fun yEn(pts: FloatArray, x: Float): Float {
        val k = ((x + paso) / paso).toInt().coerceIn(0, pts.size / 2 - 1)
        return pts[2 * k + 1]
    }

    /** El punto más alto (el menor y) de la cresta cerca de [x]. */
    fun cimaCerca(pts: FloatArray, x: Float, ancho: Float): Float {
        var m = Float.MAX_VALUE
        var i = 0
        while (i < pts.size) {
            if (abs(pts[i] - x) < ancho && pts[i + 1] < m) m = pts[i + 1]
            i += 2
        }
        return m
    }

    /** Línea de montañas (o colinas): pares x, y de izquierda a derecha. [agudeza] 0 = suaves, 1 = picos. */
    fun cresta(base: Float, amp: Float, esc: Float, semilla: Int, octavas: Int, agudeza: Float, ox: Float = 0f): FloatArray {
        val n = ((w + 2f * paso) / paso).toInt() + 3
        val pts = FloatArray(n * 2)
        var k = 0
        var x = -paso
        while (x <= w + paso && k < n) {
            val u = x / w * esc + ox
            val suave = fbm(u, semilla, octavas)
            var r = 0f
            var a = 1f
            var norm = 0f
            var fr = 1f
            for (o in 0 until octavas) {
                r += a * (1f - abs(2f * ruido(u * fr, semilla + o * 131) - 1f))
                norm += a
                a *= 0.5f
                fr *= 2f
            }
            r /= norm
            val v = ((1f - agudeza) * ((suave - 0.22f) / 0.56f) + agudeza * ((r - 0.26f) / 0.56f)).coerceIn(0f, 1f)
            pts[2 * k] = x
            pts[2 * k + 1] = (base - amp * v) * h
            k++
            x += paso
        }
        return pts.copyOf(2 * k)
    }

    private fun trazoDe(pts: FloatArray, dy: Float) {
        ruta.rewind()
        ruta.moveTo(pts[0], pts[1] + dy)
        var i = 2
        while (i < pts.size) {
            ruta.lineTo(pts[i], pts[i + 1] + dy)
            i += 2
        }
    }

    /** Rellena por debajo de la cresta con un degradado de arriba abajo. */
    fun montana(pts: FloatArray, arriba: Int, abajo: Int, yAbajo: Float = h) {
        var ymin = Float.MAX_VALUE
        var i = 1
        while (i < pts.size) {
            if (pts[i] < ymin) ymin = pts[i]
            i += 2
        }
        trazoDe(pts, 0f)
        ruta.lineTo(w + 4f, h)
        ruta.lineTo(-4f, h)
        ruta.close()
        rellenoConShader(LinearGradient(0f, ymin, 0f, max(yAbajo, ymin + 1f), arriba, abajo, Shader.TileMode.CLAMP))
        c.drawPath(ruta, p)
        p.shader = null
    }

    /** Rellena por debajo de la cresta con un degradado en diagonal (la cara iluminada y la que está en sombra). */
    fun duna(pts: FloatArray, luz: Int, sombra: Int) {
        var ymin = Float.MAX_VALUE
        var i = 1
        while (i < pts.size) {
            if (pts[i] < ymin) ymin = pts[i]
            i += 2
        }
        trazoDe(pts, 0f)
        ruta.lineTo(w + 4f, h)
        ruta.lineTo(-4f, h)
        ruta.close()
        rellenoConShader(LinearGradient(0f, ymin, w * 0.6f, h, luz, sombra, Shader.TileMode.CLAMP))
        c.drawPath(ruta, p)
        p.shader = null
    }

    fun rellenarPorDebajo(pts: FloatArray, shader: Shader, yFin: Float) {
        trazoDe(pts, 0f)
        ruta.lineTo(pts[pts.size - 2], yFin)
        ruta.lineTo(pts[0], yFin)
        ruta.close()
        rellenoConShader(shader)
        c.drawPath(ruta, p)
        p.shader = null
    }

    fun linea(pts: FloatArray, color: Int, ancho: Float, dy: Float = 0f) {
        trazoDe(pts, dy)
        p.shader = null
        p.style = Paint.Style.STROKE
        p.strokeWidth = ancho
        p.strokeJoin = Paint.Join.ROUND
        p.color = color
        c.drawPath(ruta, p)
        p.style = Paint.Style.FILL
    }

    fun triangulo(x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float, shader: Shader) {
        ruta.rewind()
        ruta.moveTo(x0, y0)
        ruta.lineTo(x1, y1)
        ruta.lineTo(x2, y2)
        ruta.close()
        rellenoConShader(shader)
        c.drawPath(ruta, p)
        p.shader = null
    }

    fun pino(x: Float, ybase: Float, alto: Float, ancho: Float, color: Int, pisos: Int = 4) {
        val ytop = ybase - alto
        ruta.rewind()
        ruta.moveTo(x, ytop)
        for (k in 0 until pisos) {
            val yk = ytop + alto * 0.90f * (k + 1) / pisos
            val hw = ancho * 0.5f * (0.38f + 0.62f * (k + 1) / pisos)
            ruta.lineTo(x + hw, yk)
            if (k < pisos - 1) ruta.lineTo(x + hw * 0.42f, yk - alto * 0.012f)
        }
        ruta.lineTo(x + ancho * 0.05f, ybase)
        ruta.lineTo(x - ancho * 0.05f, ybase)
        for (k in pisos - 1 downTo 0) {
            val yk = ytop + alto * 0.90f * (k + 1) / pisos
            val hw = ancho * 0.5f * (0.38f + 0.62f * (k + 1) / pisos)
            if (k < pisos - 1) ruta.lineTo(x - hw * 0.42f, yk - alto * 0.012f)
            ruta.lineTo(x - hw, yk)
        }
        ruta.close()
        relleno(color)
        c.drawPath(ruta, p)
    }

    /** Un rayo de la aurora: una tira vertical con cuatro colores de arriba abajo. */
    fun rayo(x: Float, y: Float, ancho: Float, largo: Float, c0: Int, c1: Int, c2: Int, c3: Int) {
        rellenoConShader(
            LinearGradient(
                0f, y, 0f, y + largo,
                intArrayOf(c0, c1, c2, c3),
                floatArrayOf(0f, 0.45f, 0.78f, 1f),
                Shader.TileMode.CLAMP,
            ),
        )
        c.drawRect(x, y, x + ancho, y + largo, p)
        p.shader = null
    }

    /** Orilla de un lago: una loma que sube hacia el borde izquierdo o derecho de la pantalla. */
    fun orilla(izquierda: Boolean, semilla: Int): FloatArray {
        val n = ((w + 2f * paso) / paso).toInt() + 3
        val pts = FloatArray(n * 2)
        var k = 0
        var x = -paso
        while (x <= w + paso && k < n) {
            val u = x / w
            val dd = if (izquierda) u else 1f - u
            val bulto = max(0f, 1f - dd / 0.40f).pow(1.6f)
            pts[2 * k] = x
            pts[2 * k + 1] = (0.985f - 0.17f * bulto - 0.012f * fbm(u * 14f, semilla, 3)) * h
            k++
            x += paso
        }
        return pts.copyOf(2 * k)
    }

    /** Un ave lejana: dos arcos. */
    fun ave(x: Float, y: Float, s: Float, ancho: Float, color: Int) {
        ruta.rewind()
        ruta.moveTo(x - s * 1.4f, y + s * 0.2f)
        ruta.cubicTo(x - s * 0.8f, y - s * 0.9f, x - s * 0.3f, y - s * 0.8f, x, y)
        ruta.cubicTo(x + s * 0.3f, y - s * 0.8f, x + s * 0.8f, y - s * 0.9f, x + s * 1.4f, y + s * 0.2f)
        p.shader = null
        p.style = Paint.Style.STROKE
        p.strokeWidth = ancho
        p.color = color
        c.drawPath(ruta, p)
        p.style = Paint.Style.FILL
    }

    fun estrellas(n: Int, semilla: Int, ymax: Float, tam: Float) {
        val a = Azar(semilla)
        for (i in 0 until n) {
            val x = a.f() * w
            val y = a.f().pow(1.4f) * ymax
            val q = a.f()
            val r = (0.35f + q * a.f() * 1.6f) * tam
            val al = 0.3f + 0.65f * a.f()
            disco(x, y, r, conAlfa(-1, al))
            if (r > 1.3f * tam) resplandor(x, y, r * 5f, -1, al * 0.35f)
        }
    }
}

// ------------------------------------------------------------------ 1. Montañas al atardecer

private fun montanas(d: Pincel) {
    val w = d.w
    val h = d.h
    val hor = 0.72f * h
    val capas = arrayOf(
        Capa(0.665f, 0.20f, 2.6f, 11, rgb(0xC25B79), rgb(0xE9795F), 0.85f),
        Capa(0.730f, 0.22f, 3.0f, 23, rgb(0x8A3A78), rgb(0xC4596D), 0.75f),
        Capa(0.800f, 0.22f, 2.6f, 37, rgb(0x55266F), rgb(0x8C3A70), 0.65f),
        Capa(0.885f, 0.14f, 2.4f, 41, rgb(0x2D1250), rgb(0x4B1D5E), 0.35f),
    )
    val puntos = Array(capas.size) { i ->
        val k = capas[i]
        d.cresta(k.base, k.amp, k.esc, k.semilla, 5, k.agudeza, 0.37f * i)
    }
    d.rectV(
        0f, hor + 2f,
        0f to rgb(0x160C30), 0.28f to rgb(0x3F1A5E), 0.52f to rgb(0x9B3571), 0.76f to rgb(0xEE6342), 1f to rgb(0xFFB866),
    )
    d.rect(0f, hor, w, h, rgb(0xFFB866))
    val sx = 0.60f * w
    val sy = d.cimaCerca(puntos[0], sx, 0.05f * w) - 0.035f * h
    d.resplandor(sx, sy, 0.80f * h, rgb(0xFF9A5A), 0.60f)
    d.resplandor(sx, sy, 0.32f * h, rgb(0xFFD08A), 0.70f)
    d.disco(sx, sy, 0.062f * h, rgb(0xFFF1CF))
    d.elipseSuave(0.30f * w, 0.30f * h, 0.30f * w, 0.020f * h, rgb(0xFF8D6B), 0.45f)
    d.elipseSuave(0.36f * w, 0.335f * h, 0.22f * w, 0.014f * h, rgb(0xFFC08A), 0.40f)
    d.elipseSuave(0.80f * w, 0.24f * h, 0.26f * w, 0.018f * h, rgb(0xFF7A78), 0.40f)
    d.elipseSuave(0.78f * w, 0.43f * h, 0.30f * w, 0.020f * h, rgb(0xFFA070), 0.45f)
    d.elipseSuave(0.12f * w, 0.47f * h, 0.22f * w, 0.016f * h, rgb(0xB5457E), 0.45f)
    d.elipseSuave(0.50f * w, 0.50f * h, 0.20f * w, 0.012f * h, rgb(0xFFC78F), 0.30f)
    for (i in capas.indices) {
        val k = capas[i]
        d.montana(puntos[i], k.arriba, k.abajo, (k.base + 0.02f) * h)
        if (i < 3) d.banda((k.base - 0.02f) * h, (k.base + 0.12f) * h, rgb(0xFFA06A), 0.24f - 0.05f * i, 0.55f)
    }
    val a = Azar(5)
    val colinas = d.cresta(0.935f, 0.09f, 2.2f, 61, 4, 0.2f, 1.3f)
    d.montana(colinas, rgb(0x160A26), rgb(0x0B0516))
    for (i in 0 until 46) {
        val x = a.f() * w
        val alto = (0.075f + 0.07f * a.f()) * h
        d.pino(x, d.yEn(colinas, x) + 0.01f * h, alto, alto * 0.42f, rgb(0x0C0618))
    }
}

// ------------------------------------------------------------------ 2. Lago al amanecer

private fun lago(d: Pincel) {
    val w = d.w
    val h = d.h
    val hor = 0.60f * h
    val p1 = d.cresta(0.600f, 0.17f, 3.4f, 71, 5, 0.65f)
    val p2 = d.cresta(0.605f, 0.12f, 3.0f, 83, 5, 0.50f, 0.5f)
    d.rectV(
        0f, hor,
        0f to rgb(0x3C5C8E), 0.30f to rgb(0x86A2CF), 0.62f to rgb(0xE9C4BA), 0.90f to rgb(0xFFDFB4), 1f to rgb(0xFFE7BE),
    )
    val sx = 0.50f * w
    val sy = min(d.cimaCerca(p1, sx, 0.05f * w), 0.60f * h) - 0.030f * h
    d.resplandor(sx, sy, 0.80f * h, rgb(0xFFD9A8), 0.75f)
    d.resplandor(sx, sy, 0.22f * h, rgb(0xFFF0D2), 0.8f)
    d.disco(sx, sy, 0.040f * h, rgb(0xFFFAEA))
    d.elipseSuave(0.22f * w, 0.20f * h, 0.22f * w, 0.020f * h, rgb(0xFFFFFF), 0.28f)
    d.elipseSuave(0.78f * w, 0.30f * h, 0.20f * w, 0.016f * h, rgb(0xFFE9D6), 0.35f)
    d.elipseSuave(0.60f * w, 0.14f * h, 0.16f * w, 0.012f * h, rgb(0xFFFFFF), 0.22f)

    fun montes() {
        d.montana(p1, rgb(0xA7B1CF), rgb(0xE2CFCB), 0.62f * h)
        d.montana(p2, rgb(0x6F82AC), rgb(0xB6AEC0), 0.63f * h)
    }

    montes()
    d.banda(0.52f * h, 0.62f * h, rgb(0xFFE6C8), 0.55f, 0.75f)
    // Orillas con pinos
    val a = Azar(9)
    for (lado in 0..1) {
        val x0 = if (lado == 0) 0f else 0.66f * w
        val x1 = if (lado == 0) 0.34f * w else w
        for (i in 0 until 26) {
            val x = x0 + a.f() * (x1 - x0)
            val borde = abs(x - (if (lado == 0) 0f else w)) / (0.34f * w)
            val alto = (0.17f - 0.11f * borde + 0.03f * a.f()) * h
            val yb = 0.625f * h + 0.012f * h * a.f()
            d.pino(x, yb, alto, alto * 0.40f, if (borde > 0.5f) rgb(0x1B2E44) else rgb(0x14253B))
        }
    }
    // El lago
    val yL = 0.62f * h
    d.rectV(
        yL, h,
        0f to rgb(0xF1CDB5), 0.12f to rgb(0xC4B2B8), 0.45f to rgb(0x5E7DA4), 1f to rgb(0x1F3552),
    )
    // Reflejo de las montañas
    val capa = d.c.saveLayerAlpha(0f, yL, w, h, 102)
    d.c.translate(0f, 2f * yL)
    d.c.scale(1f, -1f)
    montes()
    d.c.restoreToCount(capa)
    // Columna de sol en el agua
    d.c.save()
    d.c.clipRect(0f, yL, w, h)
    d.elipseSuave(sx, yL + 0.19f * h, 0.07f * w, 0.22f * h, rgb(0xFFEBC6), 0.55f)
    d.c.restore()
    val b = Azar(3)
    for (i in 0 until 70) {
        val t = b.f()
        val y = (0.625f + 0.37f * t.pow(1.6f)) * h
        val lw = (0.03f + 0.20f * t) * w * (0.4f + 0.6f * b.f())
        val x = sx + (b.f() - 0.5f) * 0.12f * w * (0.4f + t)
        val color = if (abs(x - sx) < 0.05f * w) rgb(0xFFF2D6) else rgb(0xE8EEF8)
        d.rect(x - lw / 2f, y, x + lw / 2f, y + max(1f, 0.0016f * h * (1f + 2f * t)), conAlfa(color, 0.25f + 0.35f * (1f - t) * b.f()))
    }
    d.banda(0.595f * h, 0.66f * h, rgb(0xFFF0DA), 0.40f, 0.45f)
}

// ------------------------------------------------------------------ 3. Bosque con niebla

private fun bosque(d: Pincel) {
    val w = d.w
    val h = d.h
    d.rectV(
        0f, h,
        0f to rgb(0x0D2A30), 0.30f to rgb(0x2A5B58), 0.60f to rgb(0x7FB3A3), 0.85f to rgb(0xC4E1CC), 1f to rgb(0xD9EBD4),
    )
    val sx = 0.70f * w
    val sy = 0.26f * h
    d.resplandor(sx, sy, 0.75f * h, rgb(0xF4F7D0), 0.55f)
    d.resplandor(sx, sy, 0.22f * h, rgb(0xFFFFE6), 0.55f)
    // Rayos de luz
    for (k in 0 until 5) {
        val ang = (100f + k * 9f) * (PI.toFloat() / 180f)
        val largo = 1.3f * h
        val a0 = ang - 0.035f
        val a1 = ang + 0.035f
        d.triangulo(
            sx, sy,
            sx + largo * cos(a0), sy + largo * sin(a0),
            sx + largo * cos(a1), sy + largo * sin(a1),
            LinearGradient(sx, sy, sx + largo * cos(ang), sy + largo * sin(ang), argb(0x30, 0xFFFFF0), argb(0x00, 0xFFFFF0), Shader.TileMode.CLAMP),
        )
    }
    val arriba = intArrayOf(rgb(0x8EB7A9), rgb(0x6A9C90), rgb(0x477C73), rgb(0x2B5A55), rgb(0x14383A), rgb(0x08201F))
    val abajo = intArrayOf(rgb(0xB5D2BE), rgb(0x8FB9A6), rgb(0x6C9E8E), rgb(0x456E64), rgb(0x22494A), rgb(0x0F2D2E))
    val bases = floatArrayOf(0.52f, 0.60f, 0.68f, 0.78f, 0.89f, 1.02f)
    val alturas = floatArrayOf(0.065f, 0.085f, 0.11f, 0.15f, 0.20f, 0.27f)
    for (i in 0 until 6) {
        val a = Azar(100 + i)
        val base = bases[i]
        val pts = d.cresta(base, 0.05f + 0.01f * i, 2.0f + 0.4f * i, 130 + i, 4, 0.2f, 0.7f * i)
        d.montana(pts, arriba[i], abajo[i], min(h, (base + 0.18f) * h))
        val n = 34 + 18 * i
        for (j in 0 until n) {
            val x = a.f() * w
            val yb = d.yEn(pts, x) + 0.008f * h
            val alto = alturas[i] * h * (0.7f + 0.6f * a.f())
            d.pino(x, yb, alto, alto * 0.40f, arriba[i], 5)
        }
        if (i < 5) d.banda((base - 0.04f) * h, (base + 0.16f) * h, rgb(0xD3EBDC), 0.40f - 0.03f * i, 0.55f)
    }
}

// ------------------------------------------------------------------ 4. Aurora boreal

private fun aurora(d: Pincel) {
    val w = d.w
    val h = d.h
    d.rectV(0f, h, 0f to rgb(0x02040E), 0.45f to rgb(0x061729), 0.75f to rgb(0x0B3447), 1f to rgb(0x0E4A55))
    d.estrellas(260, 7, 0.66f * h, h / 540f)
    val n = 230
    val pasoRayo = w / n
    // base, largo, color de abajo, color de arriba, fase, semilla
    val bandas = arrayOf(
        floatArrayOf(0.46f, 0.22f, 0f, 0f, 0.0f, 301f),
        floatArrayOf(0.38f, 0.16f, 0f, 0f, 1.9f, 313f),
    )
    val coloresA = intArrayOf(rgb(0x37F2A4), rgb(0x48E8C0))
    val coloresB = intArrayOf(rgb(0x9A55FF), rgb(0xCC4DFF))
    for (banda in bandas.indices) {
        val base = bandas[banda][0]
        val largo = bandas[banda][1]
        val fase = bandas[banda][4]
        val sem = bandas[banda][5].toInt()
        val colA = coloresA[banda]
        val colB = coloresB[banda]
        for (i in 0 until n) {
            val x = (i + 0.5f) * pasoRayo
            val u = x / w
            val yb = (base + 0.075f * sin(u * 2f * PI.toFloat() * 1.1f + fase) + 0.035f * sin(u * 2f * PI.toFloat() * 3.3f + fase * 1.7f)) * h
            val ln = largo * (0.45f + 0.9f * fbm(u * 9f, sem, 3)) * h
            val al = 0.20f + 0.65f * fbm(u * 5f + 3f, sem + 5, 3)
            d.rayo(
                x - pasoRayo * 0.62f, yb - ln, pasoRayo * 1.24f, ln,
                conAlfa(colB, 0f), conAlfa(colB, al * 0.22f), conAlfa(colA, al * 0.60f), conAlfa(rgb(0xB8FFD0), al * 0.95f),
            )
        }
    }
    // Brillo verde del horizonte
    d.banda(0.58f * h, 0.80f * h, rgb(0x2FE0A0), 0.22f, 0.7f)
    // Montañas oscuras con la cima nevada
    val m0 = d.cresta(0.74f, 0.16f, 3.0f, 411, 5, 0.7f, 0f)
    d.montana(m0, rgb(0x0A2438), rgb(0x06141F), 0.79f * h)
    d.linea(m0, argb(0x40, 0xBFE8F0), max(1f, h / 700f))
    val m1 = d.cresta(0.82f, 0.14f, 2.4f, 421, 5, 0.7f, 0.4f)
    d.montana(m1, rgb(0x04101A), rgb(0x02070D), 0.87f * h)
    // Lago helado con reflejo verde
    d.rectV(0.84f * h, h, 0f to rgb(0x0B3A46), 0.45f to rgb(0x06202C), 1f to rgb(0x020A12))
    d.banda(0.84f * h, h, rgb(0x2FE0A0), 0.20f, 0.25f)
    val a = Azar(21)
    for (lado in 0..1) {
        val orilla = d.orilla(lado == 0, 457 + lado)
        d.rellenarPorDebajo(
            orilla,
            LinearGradient(0f, 0.80f * h, 0f, h, rgb(0x04101A), rgb(0x010306), Shader.TileMode.CLAMP),
            h + 4f,
        )
        for (i in 0 until 24) {
            val xx = if (lado == 0) a.f() * 0.38f * w else w - a.f() * 0.38f * w
            val dd = if (lado == 0) xx / w else 1f - xx / w
            val bulto = max(0f, 1f - dd / 0.40f).pow(1.6f)
            val yb = (0.985f - 0.17f * bulto) * h + 0.01f * h
            val alto = (0.15f + 0.12f * (if (dd < 0.40f) 1f - dd / 0.40f else 0f) + 0.05f * a.f()) * h
            d.pino(xx, yb, alto, alto * 0.42f, rgb(0x020509), 5)
        }
    }
}

// ------------------------------------------------------------------ 5. Playa al atardecer

private fun playa(d: Pincel) {
    val w = d.w
    val h = d.h
    val hor = 0.60f * h
    d.rectV(
        0f, hor,
        0f to rgb(0x241848), 0.26f to rgb(0x5E2A78), 0.50f to rgb(0xC4466F), 0.74f to rgb(0xFF8A58), 1f to rgb(0xFFCB86),
    )
    val sx = 0.50f * w
    val sy = 0.585f * h
    d.resplandor(sx, sy, 0.78f * h, rgb(0xFFA562), 0.70f)
    d.resplandor(sx, sy, 0.26f * h, rgb(0xFFD79A), 0.75f)
    d.disco(sx, sy, 0.055f * h, rgb(0xFFF0CE))
    d.elipseSuave(0.24f * w, 0.30f * h, 0.30f * w, 0.022f * h, rgb(0xFF7A7A), 0.40f)
    d.elipseSuave(0.30f * w, 0.35f * h, 0.22f * w, 0.014f * h, rgb(0xFFC08A), 0.35f)
    d.elipseSuave(0.78f * w, 0.22f * h, 0.26f * w, 0.020f * h, rgb(0x2E1858), 0.50f)
    d.elipseSuave(0.74f * w, 0.38f * h, 0.30f * w, 0.020f * h, rgb(0xFF8A70), 0.45f)
    d.elipseSuave(0.10f * w, 0.50f * h, 0.18f * w, 0.012f * h, rgb(0xFFB07A), 0.35f)
    d.elipseSuave(0.52f * w, 0.46f * h, 0.22f * w, 0.011f * h, rgb(0xFFD39C), 0.35f)
    // Isla lejana
    val isla = FloatArray(81 * 2)
    for (i in 0..80) {
        isla[2 * i] = 0.78f * w + i * 3f
        isla[2 * i + 1] = hor - 0.028f * h * max(0f, sin(PI.toFloat() * i / 80f)).pow(0.8f) - 0.004f * h * ruido(i * 0.3f, 5)
    }
    d.rellenarPorDebajo(isla, LinearGradient(0f, hor - 0.03f * h, 0f, hor, rgb(0x6B2E62), rgb(0x6B2E62), Shader.TileMode.CLAMP), hor)
    // Mar
    d.rectV(hor, 0.84f * h, 0f to rgb(0xF4A366), 0.15f to rgb(0xC9587A), 0.50f to rgb(0x5A2D78), 1f to rgb(0x2B1D55))
    // Camino del sol
    val a = Azar(4)
    d.c.save()
    d.c.clipRect(sx - 0.05f * w, hor, sx + 0.05f * w, hor + 0.20f * h)
    d.rectV(hor, 0.80f * h, 0f to argb(0xB0, 0xFFE2A8), 0.6f to argb(0x40, 0xFFB878), 1f to argb(0x00, 0xFFB878))
    d.c.restore()
    for (i in 0 until 110) {
        val t = a.f()
        val y = hor + (0.002f + 0.195f * t.pow(1.5f)) * h
        val lw = (0.02f + 0.10f * t) * w * (0.3f + 0.7f * a.f())
        val x = sx + (a.f() - 0.5f) * 0.14f * w * (0.3f + t)
        d.rect(x - lw / 2f, y, x + lw / 2f, y + max(1f, 0.0015f * h * (1f + 2f * t)), conAlfa(rgb(0xFFE8BE), 0.18f + 0.4f * (1f - t) * a.f()))
    }
    for (i in 0 until 55) {
        val t = a.f()
        val y = hor + (0.004f + 0.19f * t.pow(1.4f)) * h
        val lw = (0.04f + 0.18f * t) * w * (0.3f + 0.7f * a.f())
        val x = a.f() * w
        d.rect(x - lw / 2f, y, x + lw / 2f, y + max(1f, 0.0012f * h * (1f + 2f * t)), conAlfa(rgb(0xFFC8A0), 0.07f + 0.1f * (1f - t)))
    }
    // Orilla: arena mojada y espuma
    val orilla = FloatArray(321 * 2)
    for (i in 0..320) {
        val x = i / 320f * w
        orilla[2 * i] = x
        orilla[2 * i + 1] = (0.805f + 0.014f * sin(x / w * 9f + 0.7f) + 0.006f * sin(x / w * 23f)) * h
    }
    d.rellenarPorDebajo(
        orilla,
        LinearGradient(
            0f, 0.80f * h, 0f, h,
            intArrayOf(rgb(0xC27889), rgb(0x8A4F72), rgb(0x4A2A52), rgb(0x2A1A3E)),
            floatArrayOf(0f, 0.25f, 0.6f, 1f),
            Shader.TileMode.CLAMP,
        ),
        h + 4f,
    )
    d.linea(orilla, argb(0xCC, 0xFFEFE0), max(1.5f, h / 330f))
    d.linea(orilla, argb(0x55, 0xFFE0D0), max(3f, h / 120f), -0.006f * h)
    // Aves
    val aves = arrayOf(
        floatArrayOf(0.18f, 0.20f, 1.0f), floatArrayOf(0.22f, 0.17f, 0.8f), floatArrayOf(0.27f, 0.21f, 0.7f),
        floatArrayOf(0.66f, 0.13f, 0.9f), floatArrayOf(0.70f, 0.16f, 0.6f),
    )
    for (ave in aves) {
        d.ave(ave[0] * w, ave[1] * h, 0.016f * h * ave[2], max(1.2f, h / 420f) * ave[2], rgb(0x2B1648))
    }
}

// ------------------------------------------------------------------ 6. Dunas con luna

private fun dunas(d: Pincel) {
    val w = d.w
    val h = d.h
    val hor = 0.66f * h
    d.rectV(
        0f, hor + 4f,
        0f to rgb(0x0A0920), 0.30f to rgb(0x231248), 0.58f to rgb(0x6B2A6E), 0.82f to rgb(0xD5605A), 1f to rgb(0xF59A62),
    )
    d.estrellas(190, 17, 0.50f * h, h / 540f)
    // Luna llena con cráteres
    val mx = 0.20f * w
    val my = 0.20f * h
    val mr = 0.052f * h
    d.resplandor(mx, my, 0.30f * h, rgb(0xFFE2B0), 0.30f)
    d.disco(mx, my, mr, rgb(0xFFF3D8))
    val crateres = arrayOf(
        floatArrayOf(-0.30f, -0.20f, 0.22f, 0.10f), floatArrayOf(0.25f, 0.10f, 0.30f, 0.09f),
        floatArrayOf(-0.10f, 0.38f, 0.16f, 0.08f), floatArrayOf(0.38f, -0.32f, 0.13f, 0.07f),
    )
    for (q in crateres) d.disco(mx + q[0] * mr, my + q[1] * mr, q[2] * mr, conAlfa(rgb(0xB8A27A), q[3] * 2.2f))
    d.resplandor(0.66f * w, hor, 0.55f * h, rgb(0xFF9A5A), 0.5f)
    // base, amplitud, frecuencia, semilla, color iluminado, color en sombra
    val bases = floatArrayOf(0.690f, 0.760f, 0.850f, 0.960f)
    val amps = floatArrayOf(0.060f, 0.085f, 0.110f, 0.130f)
    val frecs = floatArrayOf(1.3f, 1.5f, 1.1f, 0.9f)
    val semillas = intArrayOf(501, 511, 521, 531)
    val luces = intArrayOf(rgb(0xD97364), rgb(0xA84B66), rgb(0x6A2F63), rgb(0x381A4A))
    val sombras = intArrayOf(rgb(0xB5566A), rgb(0x7B3668), rgb(0x442457), rgb(0x1E0F34))
    for (i in 0 until 4) {
        val sem = semillas[i]
        val f = frecs[i]
        val n = ((w + 2f * d.paso) / d.paso).toInt() + 3
        val pts = FloatArray(n * 2)
        var k = 0
        var x = -d.paso
        while (x <= w + d.paso && k < n) {
            val u = x / w
            val tau = 2f * PI.toFloat()
            var v = 0.55f * sin(u * tau * f + sem * 0.1f) + 0.30f * sin(u * tau * f * 2.3f + sem * 0.37f) + 0.15f * (fbm(u * 6f, sem, 3) - 0.5f) * 2f
            v = (v + 1f) / 2f
            pts[2 * k] = x
            pts[2 * k + 1] = (bases[i] - amps[i] * v) * h
            k++
            x += d.paso
        }
        val cresta = pts.copyOf(2 * k)
        d.duna(cresta, luces[i], sombras[i])
        d.linea(cresta, conAlfa(rgb(0xFFC890), 0.45f - 0.08f * i), max(1f, h / 540f))
        if (i < 3) d.banda((bases[i] - amps[i]) * h, (bases[i] + 0.06f) * h, rgb(0xFF9A6A), 0.16f, 0.6f)
    }
}
