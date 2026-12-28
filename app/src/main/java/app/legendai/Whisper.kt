package app.legendai

import java.util.concurrent.Executors

fun interface Progress { fun on(percent: Int) }

object Whisper {
    /** Uma transcrição por vez. */
    val executor = Executors.newSingleThreadExecutor()
    init { System.loadLibrary("legendwhisper") }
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
    @Synchronized fun cancel() { flag.set(true); if (token != 0L) Whisper.cancelToken(token) }
    @Synchronized fun free() { if (token != 0L) Whisper.freeToken(token); token = 0 }
}
