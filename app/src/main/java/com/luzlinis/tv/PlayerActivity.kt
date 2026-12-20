package com.luzlinis.tv

import android.content.Context
import android.os.Bundle
import android.util.Log
import android.view.KeyEvent
import android.view.SurfaceView
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import kotlinx.coroutines.delay

internal enum class EstadoReproductor { CARGANDO, VIENDO, ERROR }

/**
 * Reproductor a pantalla completa de los canales por internet (emisiones HLS .m3u8).
 * Mando: ◀ ▶ (o ▲ ▼, o canal +/−) cambian de canal, OK muestra/oculta la información
 * o reintenta si hubo un fallo, Atrás sale y vuelve al launcher.
 */
class PlayerActivity : ComponentActivity() {

    private var canales: List<Canal> = emptyList()
    private var indice by mutableIntStateOf(0)
    private var estado by mutableStateOf(EstadoReproductor.CARGANDO)
    private var cargando by mutableStateOf(true)
    private var mensajeError by mutableStateOf("")
    private var relacion by mutableFloatStateOf(16f / 9f)
    private var infoTick by mutableIntStateOf(0)

    private var player: ExoPlayer? = null
    private val superficie by lazy { SurfaceView(this) }
    private val origen by lazy {
        DefaultHttpDataSource.Factory()
            .setUserAgent("LUZLINIS-TV")
            .setConnectTimeoutMs(12_000)
            .setReadTimeoutMs(12_000)
    }

    private val oyente = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_READY -> {
                    cargando = false
                    if (estado != EstadoReproductor.VIENDO) {
                        estado = EstadoReproductor.VIENDO
                        Log.i(TAG, "canal=${canalActual().id} estado=READY")
                    }
                }
                Player.STATE_BUFFERING -> cargando = true
                else -> Unit
            }
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.width > 0 && videoSize.height > 0) {
                relacion = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val p = player ?: return
            if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                // La emisión avanzó más rápido de lo que se descargaba: se vuelve al directo.
                p.seekToDefaultPosition()
                p.prepare()
                return
            }
            val canal = canalActual()
            cargando = false
            estado = EstadoReproductor.ERROR
            mensajeError = mensajeDe(error, canal)
            Log.i(TAG, "canal=${canal.id} estado=ERROR codigo=${error.errorCodeName}")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        canales = Canales.cargarLocal(this)
        if (canales.isEmpty()) {
            Toast.makeText(this, "No hay canales en la lista", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        val pedido = intent.getStringExtra(EXTRA_CANAL)
        indice = canales.indexOfFirst { it.id == pedido }.coerceAtLeast(0)

        val tamano = leerTamano(getSharedPreferences("luzlinis", Context.MODE_PRIVATE))
        setContent {
            PantallaAdaptada(tamano) {
                PantallaReproductor(
                    superficie = superficie,
                    relacion = relacion,
                    estado = estado,
                    cargando = cargando,
                    canal = canales[indice],
                    numero = indice + 1,
                    total = canales.size,
                    mensajeError = mensajeError,
                    infoTick = infoTick,
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (canales.isEmpty()) return
        val p = ExoPlayer.Builder(this).build()
        p.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            true,
        )
        p.setVideoSurfaceView(superficie)
        p.addListener(oyente)
        player = p
        reproducir()
    }

    override fun onStop() {
        val p = player
        player = null
        if (p != null) {
            p.removeListener(oyente)
            p.release()
        }
        super.onStop()
    }

    private fun canalActual(): Canal = canales[indice.coerceIn(0, canales.size - 1)]

    private fun reproducir() {
        val p = player ?: return
        val canal = canalActual()
        estado = EstadoReproductor.CARGANDO
        cargando = true
        mensajeError = ""
        infoTick++
        Log.i(TAG, "canal=${canal.id} estado=CARGANDO")
        val fuente = HlsMediaSource.Factory(origen).createMediaSource(MediaItem.fromUri(canal.url))
        p.setMediaSource(fuente)
        p.prepare()
        p.playWhenReady = true
    }

    private fun cambiar(paso: Int) {
        indice = (indice + paso + canales.size) % canales.size
        reproducir()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val accion: (() -> Unit) = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_CHANNEL_UP,
            KeyEvent.KEYCODE_PAGE_UP,
            KeyEvent.KEYCODE_MEDIA_NEXT,
            KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD,
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { { cambiar(1) } }

            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_CHANNEL_DOWN,
            KeyEvent.KEYCODE_PAGE_DOWN,
            KeyEvent.KEYCODE_MEDIA_PREVIOUS,
            KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD,
            KeyEvent.KEYCODE_MEDIA_REWIND -> { { cambiar(-1) } }

            // Menú / Info: enseñan el nombre del canal, igual que OK.
            KeyEvent.KEYCODE_MENU,
            KeyEvent.KEYCODE_INFO,
            KeyEvent.KEYCODE_TV_CONTENTS_MENU -> { { infoTick++ } }

            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                {
                    if (estado == EstadoReproductor.ERROR) reproducir() else infoTick++
                }
            }

            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                {
                    val p = player
                    if (p != null) p.playWhenReady = !p.playWhenReady
                }
            }

            KeyEvent.KEYCODE_MEDIA_PLAY -> {
                { player?.playWhenReady = true }
            }

            KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                { player?.playWhenReady = false }
            }

            KeyEvent.KEYCODE_MEDIA_STOP -> {
                { finish() }
            }

            else -> return super.dispatchKeyEvent(event)
        }
        // Una pulsación larga no debe saltar de canal en canal.
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) accion()
        return true
    }

    private fun mensajeDe(e: PlaybackException, canal: Canal): String {
        val causa = e.cause
        if (causa is HttpDataSource.InvalidResponseCodeException) {
            return when (causa.responseCode) {
                403, 451 ->
                    if (canal.solo != null) {
                        "Este canal solo se puede ver desde ${paisDe(canal.solo)}."
                    } else {
                        "Este canal no está disponible desde tu ubicación."
                    }
                404, 410 -> "Este canal ya no emite en esa dirección."
                else -> "El servidor del canal respondió con el error ${causa.responseCode}."
            }
        }
        return when (e.errorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                "No hay conexión con el canal. Revisa tu internet."
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ->
                "Este canal ya no emite en esa dirección."
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED ->
                "La emisión de este canal no se entiende."
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ->
                "Esta TV no puede reproducir el vídeo de este canal."
            else -> "No se pudo abrir la emisión (${e.errorCodeName})."
        }
    }

    private fun paisDe(codigo: String): String = when (codigo.uppercase()) {
        "ES" -> "España"
        else -> codigo.uppercase()
    }

    companion object {
        const val EXTRA_CANAL = "canal"
        private const val TAG = "LuzPlayer"
    }
}

@Composable
private fun PantallaReproductor(
    superficie: SurfaceView,
    relacion: Float,
    estado: EstadoReproductor,
    cargando: Boolean,
    canal: Canal,
    numero: Int,
    total: Int,
    mensajeError: String,
    infoTick: Int,
) {
    // La franja con el nombre del canal se enseña al cambiar de canal y se esconde sola.
    var infoVisible by androidx.compose.runtime.remember { mutableStateOf(true) }
    LaunchedEffect(infoTick) {
        infoVisible = true
        delay(4_500)
        infoVisible = false
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        AndroidView(
            factory = { superficie },
            modifier = Modifier.aspectRatio(relacion),
        )

        if (estado == EstadoReproductor.ERROR) {
            PanelError(canal, mensajeError)
        } else if (cargando) {
            Cargando(canal)
        }

        Informacion(
            canal = canal,
            numero = numero,
            total = total,
            visible = infoVisible || estado == EstadoReproductor.ERROR,
        )
    }
}

@Composable
private fun Cargando(canal: Canal) {
    val transicion = rememberInfiniteTransition(label = "carga")
    val giro by transicion.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(1_100, easing = LinearEasing)),
        label = "giro",
    )
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Canvas(modifier = Modifier.size(64.dp)) {
            val grosor = 6.dp.toPx()
            drawArc(
                brush = LuzColors.Accent,
                startAngle = giro,
                sweepAngle = 110f,
                useCenter = false,
                topLeft = androidx.compose.ui.geometry.Offset(grosor / 2f, grosor / 2f),
                size = androidx.compose.ui.geometry.Size(size.width - grosor, size.height - grosor),
                style = Stroke(width = grosor, cap = StrokeCap.Round),
            )
        }
        Spacer(Modifier.height(18.dp))
        BasicText(
            text = "Cargando ${canal.nombre}…",
            style = TextStyle(color = LuzColors.TextSecondary, fontSize = 20.sp),
        )
    }
}

@Composable
private fun PanelError(canal: Canal, mensaje: String) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 80.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        BasicText(
            text = "No se pudo reproducir ${canal.nombre}",
            style = TextStyle(
                color = LuzColors.TextPrimary,
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            ),
        )
        Spacer(Modifier.height(12.dp))
        BasicText(
            text = mensaje,
            style = TextStyle(
                color = LuzColors.TextSecondary,
                fontSize = 20.sp,
                textAlign = TextAlign.Center,
            ),
        )
        Spacer(Modifier.height(24.dp))
        BasicText(
            text = "OK: reintentar   ·   ◀ ▶: otro canal   ·   Atrás: salir",
            style = TextStyle(color = LuzColors.TextSecondary, fontSize = 16.sp, textAlign = TextAlign.Center),
        )
    }
}

@Composable
private fun Informacion(canal: Canal, numero: Int, total: Int, visible: Boolean) {
    val alfa by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(durationMillis = 260),
        label = "infoAlfa",
    )
    val transicion = rememberInfiniteTransition(label = "vivo")
    val latido by transicion.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "latido",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = alfa },
        contentAlignment = Alignment.BottomStart,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000))))
                .padding(start = 56.dp, end = 56.dp, top = 56.dp, bottom = 36.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(text = canal.emoji, style = TextStyle(fontSize = 44.sp))
            Spacer(Modifier.width(18.dp))
            Column(modifier = Modifier.weight(1f)) {
                BasicText(
                    text = canal.nombre,
                    maxLines = 1,
                    style = TextStyle(
                        color = LuzColors.TextPrimary,
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                )
                BasicText(
                    text = canal.grupo + (if (canal.grupo.isEmpty()) "" else "   ·   ") + "◀ ▶ cambiar de canal   ·   Atrás: salir",
                    maxLines = 1,
                    style = TextStyle(color = LuzColors.TextSecondary, fontSize = 16.sp),
                )
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color(0x33FFFFFF))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .graphicsLayer { alpha = latido }
                        .clip(CircleShape)
                        .background(LuzColors.Pink),
                )
                Spacer(Modifier.width(8.dp))
                BasicText(
                    text = "EN VIVO",
                    style = TextStyle(
                        color = LuzColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp,
                    ),
                )
            }
            Spacer(Modifier.width(24.dp))
            BasicText(
                text = "$numero / $total",
                style = TextStyle(color = LuzColors.TextSecondary, fontSize = 20.sp),
            )
        }
    }
}
