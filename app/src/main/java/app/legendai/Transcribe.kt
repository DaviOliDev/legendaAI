package app.legendai

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.io.File

@Composable
fun TranscribePanel(uri: Uri, visible: Boolean, onCues: (List<Cue>) -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val main = androidx.core.content.ContextCompat.getMainExecutor(context)
    val dir = remember { File(context.filesDir, "models/whisper").apply { mkdirs() } }
    fun installed() = dir.listFiles { f -> f.extension == "bin" }?.firstOrNull()
    var model by remember { mutableStateOf(installed()) }
    var job by remember { mutableStateOf<Job?>(null) }
    var percent by remember { mutableStateOf<Int?>(null) }
    var stage by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var importing by remember { mutableStateOf(false) }

    val prefs = remember { context.getSharedPreferences("legend", 0) }
    var remote by remember { mutableStateOf(prefs.getBoolean("remote", false)) }
    var host by remember { mutableStateOf(prefs.getString("host", "")!!) }
    var key by remember { mutableStateOf(prefs.getString("key", "")!!) }
    fun mode(pc: Boolean) { remote = pc; prefs.edit().putBoolean("remote", pc).apply() }

    fun cancel() { job?.let { it.cancel(); stage = "Cancelando..." } }
    DisposableEffect(Unit) { onDispose { cancel() } }
    DisposableEffect(job != null) { view.keepScreenOn = job != null; onDispose { view.keepScreenOn = false } }

    val picker = rememberLauncherForActivityResult(OpenDocument()) { source ->
        if (source != null) {
            message = "Importando modelo..."
            importing = true
            Thread {
                var part: File? = null
                val result = runCatching {
                    val file = File.createTempFile("import", ".part", dir).also { part = it }
                    context.contentResolver.openInputStream(source)!!.use { i -> file.outputStream().use { i.copyTo(it) } }
                    val magic = ByteArray(4).also { b -> java.io.DataInputStream(file.inputStream()).use { it.readFully(b) } }
                    // GGML_FILE_MAGIC 0x67676d6c gravado em little-endian
                    check(magic.contentEquals(byteArrayOf(0x6c, 0x6d, 0x67, 0x67))) { "não é um modelo ggml" }
                    check(file.renameTo(File(dir, "modelo-${file.length() / 1_000_000}MB.bin"))) { "não foi possível salvar" }
                }
                part?.delete()
                main.execute { model = installed(); importing = false; message = result.fold({ "Modelo instalado" }, { "Falha na importação: ${it.message}" }) }
            }.start()
        }
    }

    fun start(file: File?, bench: Boolean = false) {
        val cpu = runCatching { File("/proc/cpuinfo").readText() }.getOrDefault("")
        if (file != null && ("asimddp" !in cpu || "asimdhp" !in cpu)) { message = "Processador sem os recursos exigidos (dotprod/fp16)"; return }
        runCatching { Whisper.executor }.onFailure { message = "Falha ao carregar a biblioteca nativa: ${it.message}"; return }
        val power = context.getSystemService(android.os.PowerManager::class.java)
        fun heat() = if (android.os.Build.VERSION.SDK_INT >= 29) power.currentThermalStatus else 0
        val stop = Job()
        job = stop; percent = null; stage = "Carregando modelo..."; message = ""
        val app = context.applicationContext
        Whisper.executor.execute {
            var handle = 0L
            val result = runCatching {
                if (stop.cancelled) return@runCatching
                if (file != null) handle = Whisper.load(file)
                var benchDone = false
                var times = ""
                var best = Long.MAX_VALUE
                main.execute { stage = "Extraindo áudio..." }
                val all = mutableListOf<Cue>()
                var language = "auto"
                decodeAudio(app, uri, { stop.cancelled || benchDone }) { audio, startMs, total ->
                    fun report(p: Int) {
                        val done = if (total > 0) ((startMs + audio.size / 16 * p / 100) * 100 / total).toInt().coerceIn(0, 99) else null
                        main.execute { if (!stop.cancelled) percent = done; if (!stop.cancelled) stage = "Reconhecendo falas..." + if (language == "auto") "" else " ($language)" }
                    }
                    report(0)
                    if (audio.all { kotlin.math.abs(it) < 0.005f }) return@decodeAudio // silêncio
                    fun cool() {
                        var paused = false
                        while (heat() >= 3 && !stop.cancelled) { // 3 = aquecimento severo
                            if (!paused) main.execute { if (!stop.cancelled) stage = "Pausado para o celular esfriar..." }
                            paused = true
                            Thread.sleep(500)
                        }
                        if (paused) main.execute { if (!stop.cancelled) stage = "Reconhecendo falas..." }
                    }
                    if (file != null) cool()
                    if (stop.cancelled) return@decodeAudio
                    val input = if (audio.size < 17600) audio.copyOf(17600) else audio
                    if (bench) {
                        val sample = input.copyOf(minOf(input.size, 16000 * 30))
                        for (n in listOf(2, 4, 6)) {
                            cool()
                            if (stop.cancelled) break
                            val t0 = android.os.SystemClock.elapsedRealtime()
                            checkNotNull(Whisper.run(handle, sample, "auto", { if (it < 0) cool() }, stop.handle, n)) { "Teste interrompido" }
                            val ms = android.os.SystemClock.elapsedRealtime() - t0
                            times += "$n threads: ${ms / 1000.0} s\n"
                            if (ms < best) { best = ms; prefs.edit().putInt("threads", n).apply() }
                        }
                        benchDone = true
                        return@decodeAudio
                    }
                    val bytes = if (file == null) sendToPc(host, key, input, language, stop) else Whisper.run(handle, input, language, { if (it < 0) cool() else report(it) }, stop.handle, if (heat() >= 2) 2 else prefs.getInt("threads", 4))
                    if (stop.cancelled) return@decodeAudio
                    val lines = checkNotNull(bytes) { "Falha no reconhecimento" }.decodeToString().lines()
                    val found = lines.drop(1).mapNotNull { line ->
                        val f = line.split('\t')
                        val text = f.getOrNull(2)?.trim().orEmpty()
                        if (text.isEmpty() || (text.startsWith("[") && text.endsWith("]"))) null
                        else {
                            val length = audio.size / 16L // limita ao fim real do bloco
                            val a = f[0].toLong().coerceIn(0, length)
                            val b = f[1].toLong().coerceIn(a, length)
                            if (b > a) Cue(startMs + a, startMs + b, text) else null
                        }
                    }
                    if (found.isNotEmpty()) language = lines[0]
                    all += found
                    val snapshot = all.toList()
                    main.execute { if (!stop.cancelled) onCues(snapshot) }
                    main.execute { if (!stop.cancelled) stage = "Extraindo áudio..." }
                }
                val count = all.size
                main.execute { message = if (bench) times + "O mais rápido foi salvo" else if (count == 0) "Nenhuma fala reconhecida" else "$count trechos, idioma: $language" }
            }
            stop.free()
            main.execute {
                if (stop.cancelled) message = "Cancelado (o texto parcial foi mantido)"
                else result.onFailure { message = it.message ?: "Falha na transcrição" }
                job = null
            }
        }
    }

    if (job != null) Dialog({}, DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)) {
        Surface(shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(contentAlignment = Alignment.Center) {
                    val p = percent
                    if (p == null) CircularProgressIndicator(Modifier.size(96.dp))
                    else {
                        CircularProgressIndicator({ p / 100f }, Modifier.size(96.dp))
                        Text("$p%")
                    }
                }
                Text(stage, Modifier.padding(16.dp))
                TextButton({ cancel() }) { Text("Cancelar") }
            }
        }
    }

    if (visible) Column(horizontalAlignment = Alignment.CenterHorizontally) {
        val m = model
        Row {
            TextButton({ mode(false) }) { Text(if (!remote) "● No celular" else "No celular") }
            TextButton({ mode(true) }) { Text(if (remote) "● No PC" else "No PC") }
        }
        if (remote) {
            OutlinedTextField(host, { host = it; prefs.edit().putString("host", it).apply() }, label = { Text("IP do PC") }, singleLine = true)
            OutlinedTextField(key, { key = it; prefs.edit().putString("key", it).apply() }, label = { Text("Chave") }, singleLine = true)
            Button({ start(null) }, enabled = job == null && host.isNotBlank()) { Text("Transcrever no PC") }
        } else if (m == null) Button({ picker.launch(arrayOf("*/*")) }, enabled = !importing) { Text("Importar modelo Whisper") }
        else {
            Button({ start(m) }, enabled = job == null) { Text("Transcrever falas") }
            TextButton({ picker.launch(arrayOf("*/*")) }) { Text("Importar outro modelo") }
            TextButton({
                val all = dir.listFiles { f -> f.extension == "bin" }!!.sortedBy { it.name }
                model = all[(all.indexOf(m) + 1) % all.size]
            }) { Text("Em uso: ${m.name} (tocar para trocar)") }
            TextButton({ start(m, true) }, enabled = job == null) { Text("Testar velocidade neste vídeo") }
            TextButton({ Whisper.executor.execute { Whisper.unload() }; m.delete(); model = installed() }, enabled = job == null) { Text("Excluir modelo (${m.length() / 1_000_000} MB)") }
        }
        if (message.isNotEmpty()) Text(message)
    }
}
