package app.legendai

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.*
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private var video by mutableStateOf<Uri?>(null)

    @Suppress("DEPRECATION")
    private fun read(i: Intent): Uri? = i.data ?: i.getParcelableExtra(Intent.EXTRA_STREAM)

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); read(intent)?.let { video = it } }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        video = read(intent)
        setContent {
            MaterialTheme(darkColorScheme(primary = Color(0xFF2EE6C5), onPrimary = Color(0xFF00201A), background = Color(0xFF0E1113), surface = Color(0xFF15191C), onSurface = Color(0xFFE8ECEF))) {
                Surface(Modifier.fillMaxSize()) {
                    val pick = rememberLauncherForActivityResult(OpenDocument()) { if (it != null) video = it }
                    val current = video
                    if (current == null) Box(Modifier.fillMaxSize(), Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Legend AI", Modifier.padding(24.dp), fontSize = 34.sp)
                        Button({ pick.launch(arrayOf("video/*")) }, Modifier.height(64.dp)) { Text("Selecionar vídeo", fontSize = 20.sp) }
                    }
                    } else key(current) { Player(current) { video = null } }
                }
            }
        }
    }

    @Composable
    private fun Player(uri: Uri, home: () -> Unit) {
        var ratio by remember { mutableFloatStateOf(16f / 9) }
        var playing by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf("") }
        val player = remember {
            ExoPlayer.Builder(this).build().apply {
                setAudioAttributes(AudioAttributes.DEFAULT, true)
                addListener(object : Player.Listener {
                    override fun onVideoSizeChanged(s: VideoSize) { if (s.height > 0) ratio = s.width * s.pixelWidthHeightRatio / s.height }
                    override fun onIsPlayingChanged(p: Boolean) { playing = p }
                    override fun onPlayerError(e: PlaybackException) { error = "Não foi possível reproduzir: ${e.errorCodeName}" }
                })
                setMediaItem(MediaItem.fromUri(uri)); prepare(); play()
            }
        }
        DisposableEffect(Unit) { onDispose { player.release() } }
        LifecycleStop { player.pause() }

        var position by remember { mutableLongStateOf(0L) }
        var duration by remember { mutableLongStateOf(0L) }
        LaunchedEffect(Unit) { while (true) { position = player.currentPosition; duration = player.duration.coerceAtLeast(0); delay(100) } }

        var cues by remember { mutableStateOf(emptyList<Cue>()) }
        var offset by remember { mutableLongStateOf(0L) }
        var size by remember { mutableFloatStateOf(20f) }
        var yellow by remember { mutableStateOf(false) }
        var box by remember { mutableStateOf(true) }
        var top by remember { mutableStateOf(false) }
        var full by remember { mutableStateOf(false) }
        var speed by remember { mutableFloatStateOf(1f) }
        var volume by remember { mutableFloatStateOf(1f) }

        val open = rememberLauncherForActivityResult(OpenDocument()) { u ->
            if (u != null) runCatching {
                val bytes = contentResolver.openInputStream(u)!!.use { it.readBytes() }
                var s = bytes.decodeToString()
                if ('\uFFFD' in s) s = String(bytes, Charsets.ISO_8859_1)
                cues = parseSubtitles(s)
                error = if (cues.isEmpty()) "Nenhuma legenda encontrada no arquivo" else ""
            }.onFailure { error = "Falha ao abrir a legenda" }
        }
        fun write(u: Uri?, vtt: Boolean) {
            if (u != null) runCatching { contentResolver.openOutputStream(u, "wt")!!.use { it.write(export(cues, vtt, offset).toByteArray()) } }
                .onFailure { error = "Falha ao salvar" }
        }
        val srt = rememberLauncherForActivityResult(CreateDocument("application/x-subrip")) { write(it, false) }
        val vtt = rememberLauncherForActivityResult(CreateDocument("text/vtt")) { write(it, true) }

        fun fullscreen(on: Boolean) {
            full = on
            WindowCompat.getInsetsController(window, window.decorView).run {
                if (on) hide(WindowInsetsCompat.Type.systemBars()) else show(WindowInsetsCompat.Type.systemBars())
            }
        }
        BackHandler { if (full) fullscreen(false) else home() }

        val screen = LocalConfiguration.current
        val landscape = screen.screenWidthDp > screen.screenHeightDp
        val width = if (full) screen.screenWidthDp.toFloat() else screen.screenWidthDp - 16f
        val height = minOf(width / ratio, screen.screenHeightDp * if (full) 0.85f else if (landscape) 0.65f else 0.62f)

        val caption: @Composable () -> Unit = {
            val t = position - offset
            val text = cues.filter { t >= it.start && t < it.end }.joinToString("\n") { it.text }
            Box(Modifier.fillMaxWidth().heightIn(min = 80.dp).padding(8.dp), Alignment.Center) {
                if (text.isNotEmpty()) Text(text, Modifier.background(if (box) Color.Black else Color.Transparent).padding(6.dp),
                    color = if (yellow) Color.Yellow else Color.White, fontSize = size.sp, lineHeight = (size * 1.3f).sp, textAlign = TextAlign.Center)
            }
        }

        Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            if (!full) Row { TextButton(home) { Text("Início") }; TextButton(home) { Text("Novo vídeo") } }
            if (top) caption()
            AndroidView({ PlayerView(it).apply { useController = false; this.player = player; keepScreenOn = true } },
                Modifier.size((height * ratio).dp, height.dp))
            if (!top) caption()
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            Slider(position.toFloat().coerceIn(0f, duration.toFloat()), { player.seekTo(it.toLong()); position = it.toLong() },
                Modifier.padding(horizontal = 16.dp), valueRange = 0f..duration.coerceAtLeast(1).toFloat())
            Text("${clock(position)} / ${clock(duration)}")
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                TextButton({ player.seekTo(0) }) { Text("00:00") }
                TextButton({ player.seekTo((player.currentPosition - 10000).coerceAtLeast(0)) }) { Text("−10 s") }
                Button({ if (playing) player.pause() else { if (player.playbackState == Player.STATE_ENDED) player.seekTo(0); player.play() } }) { Text(if (playing) "Pausar" else "Tocar") }
                TextButton({ player.seekTo((player.currentPosition + 10000).coerceAtMost(duration)) }) { Text("+10 s") }
                TextButton({ speed = if (speed >= 2f) 0.5f else speed + 0.25f; player.setPlaybackSpeed(speed) }) { Text("${speed}x") }
                TextButton({ fullscreen(!full) }) { Text(if (full) "Sair" else "Tela cheia") }
            }
            TranscribePanel(uri, !full) { cues = it }
            if (!full) Column(Modifier.padding(16.dp)) {
                Text("Volume")
                Slider(volume, { volume = it; player.volume = it })
                Button({ open.launch(arrayOf("*/*")) }) { Text("Abrir legenda SRT ou VTT") }
                Text("Tamanho da fonte")
                Slider(size, { size = it }, valueRange = 14f..34f)
                Row {
                    TextButton({ yellow = !yellow }) { Text("Cor") }
                    TextButton({ box = !box }) { Text("Fundo") }
                    TextButton({ top = !top }) { Text("Posição") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ offset -= 250 }) { Text("Adiantar") }
                    Text("$offset ms")
                    TextButton({ offset += 250 }) { Text("Atrasar") }
                }
                Row {
                    TextButton({ srt.launch("legenda.srt") }, enabled = cues.isNotEmpty()) { Text("Salvar SRT") }
                    TextButton({ vtt.launch("legenda.vtt") }, enabled = cues.isNotEmpty()) { Text("Salvar VTT") }
                }
            }
        }
    }

    @Composable
    private fun LifecycleStop(action: () -> Unit) {
        DisposableEffect(Unit) {
            val o = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP) action() }
            lifecycle.addObserver(o)
            onDispose { lifecycle.removeObserver(o) }
        }
    }
}
