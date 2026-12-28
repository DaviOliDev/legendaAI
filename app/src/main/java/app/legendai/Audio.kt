package app.legendai

import android.content.Context
import android.media.*
import android.net.Uri
import java.nio.ByteOrder

private const val HZ = 16000

/** Decodifica o áudio para mono 16 kHz e entrega blocos de até 1 min, cortados num ponto silencioso. */
fun decodeAudio(context: Context, uri: Uri, cancelled: () -> Boolean, onChunk: (FloatArray, Long, Long) -> Unit) {
    val ex = MediaExtractor()
    var codec: MediaCodec? = null
    // origem do contêiner (MPEG-TS pode não começar em zero)
    val probe = MediaExtractor()
    val origin = try {
        probe.setDataSource(context, uri, null)
        for (i in 0 until probe.trackCount) probe.selectTrack(i)
        probe.sampleTime.coerceAtLeast(0)
    } finally { probe.release() }
    try {
        ex.setDataSource(context, uri, null)
        val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/") }
            ?: error("O vídeo não tem faixa de áudio compatível")
        ex.selectTrack(track)
        val format = ex.getTrackFormat(track)
        val durationMs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) / 1000 else 0
        val mime = format.getString(MediaFormat.KEY_MIME)!!
        val dec = runCatching { MediaCodec.createDecoderByType(mime) }.getOrElse { error("O aparelho não decodifica este áudio: $mime") }
        codec = dec
        dec.configure(format, null, null, 0)
        dec.start()

        val chunk = FloatArray(HZ * 60)
        var used = 0
        var done = 0L
        fun flush(count: Int) {
            if (!cancelled()) onChunk(chunk.copyOf(count), done * 1000 / HZ, durationMs)
            chunk.copyInto(chunk, 0, count, used)
            used -= count
            done += count
        }
        fun emit(v: Float) {
            chunk[used++] = v
            if (used == chunk.size) {
                val window = HZ / 5
                val cut = (used - HZ * 10 until used - window step window).minBy { s ->
                    var energy = 0f
                    for (i in s until s + window) energy += chunk[i] * chunk[i]
                    energy
                }
                flush(cut + window / 2)
            }
        }

        var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var float = false
        var seen = 0.0 // posição na escala de 16 kHz
        var sum = 0f
        var n = 0
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        while (!cancelled()) {
            if (!inputDone) {
                val i = dec.dequeueInputBuffer(10_000)
                if (i >= 0) {
                    val size = ex.readSampleData(dec.getInputBuffer(i)!!, 0)
                    if (size < 0) {
                        dec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        dec.queueInputBuffer(i, 0, size, ex.sampleTime, 0)
                        ex.advance()
                    }
                }
            }
            val o = dec.dequeueOutputBuffer(info, 10_000)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                val f = dec.outputFormat
                rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                float = f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
            }
            if (o < 0) continue
            if (info.size > 0) {
                // lacunas no áudio viram silêncio, para não deslocar as legendas
                val target = (info.presentationTimeUs - origin) * HZ / 1e6
                if (target - seen > HZ / 10) while (seen < target && !cancelled()) { emit(0f); seen++ }
                val b = dec.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder())
                b.position(info.offset)
                b.limit(info.offset + info.size)
                val frame = channels * if (float) 4 else 2
                while (b.remaining() >= frame) {
                    var v = 0f
                    repeat(channels) { v += if (float) b.float else b.short / 32768f }
                    sum += v / channels
                    n++
                    val before = seen.toLong()
                    seen += HZ.toDouble() / rate
                    val count = (seen.toLong() - before).toInt()
                    if (count > 0) {
                        val mean = sum / n
                        repeat(count) { emit(mean) }
                        sum = 0f
                        n = 0
                    }
                }
            }
            dec.releaseOutputBuffer(o, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
        }
        if (!cancelled() && used > 0) flush(used)
    } finally {
        codec?.release()
        ex.release()
    }
}
