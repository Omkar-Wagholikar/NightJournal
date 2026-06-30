package com.example.nightjournal.ai

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

object AudioPreprocessor {

    private const val TAG = "AudioPreprocessor"
    private const val TARGET_SAMPLE_RATE = 16_000

    /**
     * Returns WAV bytes (16-bit PCM, mono, 16 kHz) ready for the model.
     * WAV files recorded via AudioRecord are returned directly — no reprocessing needed.
     * Legacy M4A/AAC files are decoded, resampled, and wrapped in a WAV header.
     */
    fun processForGemma(filePath: String): ByteArray {
        if (filePath.endsWith(".wav", ignoreCase = true)) {
            Log.d(TAG, "WAV file — skipping reprocessing")
            return File(filePath).readBytes()
        }
        Log.d(TAG, "Processing legacy compressed file: $filePath")
        val (pcm, sourceSampleRate, channelCount) = decodeToPcm(filePath)
        val mono = if (channelCount > 1) mixToMono(pcm, channelCount) else pcm
        val resampled = if (sourceSampleRate != TARGET_SAMPLE_RATE)
            resample(mono, sourceSampleRate, TARGET_SAMPLE_RATE)
        else mono
        Log.d(TAG, "Output: ${resampled.size} samples at $TARGET_SAMPLE_RATE Hz")
        return toWavBytes(resampled)
    }

    /**
     * Writes [count] samples from [samples] as a 16-bit PCM WAV at 16 kHz mono.
     * Uses streaming writes — safe for large files (up to 5 min ≈ 9.6 MB).
     */
    fun writeWavFile(samples: ShortArray, count: Int, outputPath: String) {
        val dataSize = count * 2
        FileOutputStream(outputPath).use { fos ->
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            header.put("RIFF".toByteArray(Charsets.US_ASCII))
            header.putInt(36 + dataSize)
            header.put("WAVE".toByteArray(Charsets.US_ASCII))
            header.put("fmt ".toByteArray(Charsets.US_ASCII))
            header.putInt(16)
            header.putShort(1)                          // PCM
            header.putShort(1)                          // mono
            header.putInt(TARGET_SAMPLE_RATE)
            header.putInt(TARGET_SAMPLE_RATE * 2)       // byteRate
            header.putShort(2)                          // blockAlign
            header.putShort(16)                         // bitsPerSample
            header.put("data".toByteArray(Charsets.US_ASCII))
            header.putInt(dataSize)
            fos.write(header.array())

            // Write in 8 KB chunks to avoid a second large allocation
            val chunk = ByteBuffer.allocate(8192).order(ByteOrder.LITTLE_ENDIAN)
            var i = 0
            while (i < count) {
                chunk.clear()
                val end = minOf(i + 4096, count)
                while (i < end) chunk.putShort(samples[i++])
                fos.write(chunk.array(), 0, chunk.position())
            }
        }
        Log.d(TAG, "Wrote WAV: $outputPath ($count samples, ${dataSize / 1024} KB)")
    }

    // ── Internal ─────────────────────────────────────────────────────────────

    private data class DecodedAudio(
        val samples: ShortArray,
        val sampleRate: Int,
        val channelCount: Int
    )

    private fun decodeToPcm(filePath: String): DecodedAudio {
        val extractor = MediaExtractor()
        extractor.setDataSource(filePath)

        var format: MediaFormat? = null
        var trackIndex = -1
        for (i in 0 until extractor.trackCount) {
            val f = extractor.getTrackFormat(i)
            val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("audio/")) {
                format = f
                trackIndex = i
                break
            }
        }
        requireNotNull(format) { "No audio track in $filePath" }
        extractor.selectTrack(trackIndex)

        val mime = format.getString(MediaFormat.KEY_MIME)!!
        val codec = MediaCodec.createDecoderByType(mime)
        codec.configure(format, null, null, 0)
        codec.start()

        val rawChunks = mutableListOf<ByteArray>()
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var outputDone = false

        while (!outputDone) {
            if (!inputDone) {
                val idx = codec.dequeueInputBuffer(10_000)
                if (idx >= 0) {
                    val buf = codec.getInputBuffer(idx)!!
                    val n = extractor.readSampleData(buf, 0)
                    if (n < 0) {
                        codec.queueInputBuffer(idx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        codec.queueInputBuffer(idx, 0, n, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }

            val idx = codec.dequeueOutputBuffer(info, 10_000)
            if (idx >= 0) {
                val buf = codec.getOutputBuffer(idx)!!
                val bytes = ByteArray(info.size)
                buf.get(bytes)
                rawChunks.add(bytes)
                codec.releaseOutputBuffer(idx, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
            }
        }

        codec.stop()
        codec.release()

        val sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        val channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)

        val raw = rawChunks.fold(ByteArray(0)) { acc, b -> acc + b }
        val shorts = ShortArray(raw.size / 2)
        ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)

        extractor.release()
        return DecodedAudio(shorts, sampleRate, channels)
    }

    private fun mixToMono(samples: ShortArray, channels: Int): ShortArray =
        ShortArray(samples.size / channels) { i ->
            var sum = 0
            repeat(channels) { ch -> sum += samples[i * channels + ch] }
            (sum / channels).toShort()
        }

    private fun resample(input: ShortArray, from: Int, to: Int): ShortArray {
        val ratio = from.toDouble() / to.toDouble()
        val size = (input.size / ratio).toInt()
        return ShortArray(size) { i ->
            input[(i * ratio).toInt().coerceIn(0, input.size - 1)]
        }
    }

    private fun toWavBytes(samples: ShortArray): ByteArray {
        val numChannels: Short = 1
        val bitsPerSample: Short = 16
        val sampleRate = TARGET_SAMPLE_RATE
        val byteRate = sampleRate * numChannels * (bitsPerSample / 8)
        val blockAlign = (numChannels * (bitsPerSample / 8)).toShort()
        val dataSize = samples.size * 2
        val buf = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)

        // RIFF header
        buf.put("RIFF".toByteArray(Charsets.US_ASCII))
        buf.putInt(36 + dataSize)
        buf.put("WAVE".toByteArray(Charsets.US_ASCII))

        // fmt chunk
        buf.put("fmt ".toByteArray(Charsets.US_ASCII))
        buf.putInt(16)            // subchunk size for PCM
        buf.putShort(1)           // AudioFormat = PCM
        buf.putShort(numChannels)
        buf.putInt(sampleRate)
        buf.putInt(byteRate)
        buf.putShort(blockAlign)
        buf.putShort(bitsPerSample)

        // data chunk
        buf.put("data".toByteArray(Charsets.US_ASCII))
        buf.putInt(dataSize)
        samples.forEach { buf.putShort(it) }

        return buf.array()
    }
}
