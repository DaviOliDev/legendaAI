package app.legendai

import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Envia um bloco PCM de 16 bits ao PC. A resposta tem o mesmo formato do JNI. */
fun sendToPc(host: String, key: String, audio: FloatArray, language: String, job: Job): ByteArray? {
    val pcm = ByteBuffer.allocate(audio.size * 2).order(ByteOrder.LITTLE_ENDIAN)
    for (v in audio) pcm.putShort((v * 32767).toInt().coerceIn(-32768, 32767).toShort())
    val c = URL("http://${host.trim()}:8765/transcribe?lang=$language").openConnection() as HttpURLConnection
    job.connection = c
    try {
        if (job.cancelled) return null
        c.connectTimeout = 5000
        c.readTimeout = 600000
        c.doOutput = true
        c.setRequestProperty("X-Key", key.trim())
        c.setFixedLengthStreamingMode(pcm.capacity())
        c.outputStream.use { it.write(pcm.array()) }
        check(c.responseCode == 200) { if (c.responseCode == 401) "Chave do PC incorreta" else "Erro do PC: ${c.responseCode}" }
        return c.inputStream.use { it.readBytes() }
    } catch (e: java.io.IOException) {
        if (job.cancelled) return null
        error("Sem conexão com o PC: ${e.message}")
    } finally {
        job.connection = null
        c.disconnect()
    }
}
