package app.legendai

import java.util.concurrent.Executors

fun interface Progress { fun on(percent: Int) }

object Whisper {
    /** Uma transcrição por vez. */
    val executor = Executors.newSingleThreadExecutor()
    init { System.loadLibrary("legendwhisper") }
    private var cached = ""
    private var model = 0L
    /** Só chamar na thread do executor; mantém o modelo carregado. */
    fun load(file: java.io.File): Long {
        val id = file.path + file.lastModified()
        if (id == cached) return model
        unload()
        val h = open(file.path)
        check(h != -1L) { "Modelo só em inglês. Importe um sem .en" }
        check(h != 0L) { "Não foi possível carregar o modelo" }
        cached = id; model = h
        return h
    }
    fun unload() { if (cached.isNotEmpty()) close(model); cached = ""; model = 0 }
    external fun newToken(): Long
    external fun cancelToken(token: Long)
    external fun freeToken(token: Long)
    external fun open(path: String): Long
    external fun close(handle: Long)
    external fun run(handle: Long, audio: FloatArray, language: String, progress: Progress, token: Long, threads: Int): ByteArray?
}

/** Cancelamento exclusivo de cada transcrição. */
class Job {
    private val flag = java.util.concurrent.atomic.AtomicBoolean(false)
    private var token = Whisper.newToken()
    val cancelled get() = flag.get()
    val handle get() = token
    @Volatile var connection: java.net.HttpURLConnection? = null
    @Synchronized fun cancel() { connection?.let { Thread { it.disconnect() }.start() }; flag.set(true); if (token != 0L) Whisper.cancelToken(token) }
    @Synchronized fun free() { if (token != 0L) Whisper.freeToken(token); token = 0 }
}
