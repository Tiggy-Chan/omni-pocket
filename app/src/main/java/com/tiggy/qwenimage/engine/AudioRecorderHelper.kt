package com.tiggy.qwenimage.engine

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaRecorder
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * Real-time offline microphone recorder writing 16 kHz mono PCM16 WAV files directly on device,
 * plus MediaCodec-based audio/video decoder so any imported MP3/M4A/OGG/MP4 can be transcribed locally.
 */
class AudioRecorderHelper(private val scope: CoroutineScope) {
    companion object {
        const val SAMPLE_RATE = 16_000
        private const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
        private const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
        private const val MAX_IMPORT_DURATION_SEC = 1800 // 30 minutes safety cap

        /** Decodes any Android-supported audio/video URI into a 16 kHz mono PCM16 WAV file. */
        suspend fun decodeAudioUriToMono16kWav(
            context: Context,
            uri: Uri,
            destWav: File,
            maxDurationSec: Int = MAX_IMPORT_DURATION_SEC
        ): Float = withContext(Dispatchers.IO) {
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(context, uri, null)
                var audioTrackIndex = -1
                var format: MediaFormat? = null
                for (i in 0 until extractor.trackCount) {
                    val f = extractor.getTrackFormat(i)
                    val mime = f.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("audio/")) {
                        audioTrackIndex = i
                        format = f
                        break
                    }
                }
                check(audioTrackIndex >= 0 && format != null) { "所选文件不包含可解码的音轨" }
                extractor.selectTrack(audioTrackIndex)
                val mime = format.getString(MediaFormat.KEY_MIME)!!
                var srcSampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                var srcChannels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)

                val codec = MediaCodec.createDecoderByType(mime)
                val rawPcmFile = File(destWav.parentFile, "${destWav.nameWithoutExtension}.raw")
                var totalOutSamples = 0L
                val maxOutSamples = maxDurationSec.toLong() * SAMPLE_RATE.toLong()

                try {
                    codec.configure(format, null, null, 0)
                    codec.start()
                    FileOutputStream(rawPcmFile).use { pcmOut ->
                        val info = MediaCodec.BufferInfo()
                        var inputDone = false
                        var outputDone = false
                        var resampleCursor = 0.0

                        while (!outputDone && totalOutSamples < maxOutSamples) {
                            if (!inputDone) {
                                val inIdx = codec.dequeueInputBuffer(10_000)
                                if (inIdx >= 0) {
                                    val inBuf = codec.getInputBuffer(inIdx)
                                    val sampleSize = if (inBuf != null) extractor.readSampleData(inBuf, 0) else -1
                                    if (sampleSize < 0) {
                                        codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                        inputDone = true
                                    } else {
                                        codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                                        extractor.advance()
                                    }
                                }
                            }
                            val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                            if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                                val outFmt = codec.outputFormat
                                if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                    srcSampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                                }
                                if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                    srcChannels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                                }
                            } else if (outIdx >= 0) {
                                val outBuf = codec.getOutputBuffer(outIdx)
                                if (outBuf != null && info.size > 0) {
                                    outBuf.position(info.offset)
                                    outBuf.limit(info.offset + info.size)
                                    val bytes = ByteArray(info.size)
                                    outBuf.get(bytes)
                                    val shortCount = bytes.size / 2
                                    val frames = shortCount / srcChannels
                                    if (frames > 0) {
                                        val mono = FloatArray(frames)
                                        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                                        for (fIdx in 0 until frames) {
                                            var sum = 0f
                                            for (ch in 0 until srcChannels) {
                                                sum += bb.short.toFloat()
                                            }
                                            mono[fIdx] = sum / srcChannels
                                        }
                                        val ratio = srcSampleRate.toDouble() / SAMPLE_RATE.toDouble()
                                        val outChunk = ByteArrayOutputStream()
                                        while (resampleCursor < frames - 1 && totalOutSamples < maxOutSamples) {
                                            val i0 = resampleCursor.toInt()
                                            val frac = (resampleCursor - i0).toFloat()
                                            val v = mono[i0] * (1f - frac) + mono[i0 + 1] * frac
                                            val s16 = v.toInt().coerceIn(-32768, 32767)
                                            outChunk.write(s16 and 0xFF)
                                            outChunk.write((s16 ushr 8) and 0xFF)
                                            totalOutSamples++
                                            resampleCursor += ratio
                                        }
                                        resampleCursor = (resampleCursor - frames).coerceAtLeast(0.0)
                                        if (outChunk.size() > 0) pcmOut.write(outChunk.toByteArray())
                                    }
                                }
                                codec.releaseOutputBuffer(outIdx, false)
                                if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                    outputDone = true
                                }
                            }
                        }
                    }
                } finally {
                    runCatching { codec.stop() }
                    runCatching { codec.release() }
                }

                check(totalOutSamples > 0L) { "音频解码结果为空" }
                val dataBytes = totalOutSamples * 2L
                destWav.parentFile?.mkdirs()
                FileOutputStream(destWav).use { out ->
                    out.write(buildWavHeader(dataBytes, SAMPLE_RATE, 1, 16))
                    rawPcmFile.inputStream().use { it.copyTo(out) }
                }
                rawPcmFile.delete()
                totalOutSamples.toFloat() / SAMPLE_RATE.toFloat()
            } finally {
                runCatching { extractor.release() }
            }
        }

        internal fun buildWavHeader(dataSize: Long, sampleRate: Int, channels: Int, bitsPerSample: Int): ByteArray {
            val byteRate = sampleRate * channels * bitsPerSample / 8
            val blockAlign = (channels * bitsPerSample / 8).toShort()
            val riffSize = (36L + dataSize).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            val dataInt = dataSize.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            return ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray(Charsets.US_ASCII))
                putInt(riffSize)
                put("WAVE".toByteArray(Charsets.US_ASCII))
                put("fmt ".toByteArray(Charsets.US_ASCII))
                putInt(16)
                putShort(1) // PCM
                putShort(channels.toShort())
                putInt(sampleRate)
                putInt(byteRate)
                putShort(blockAlign)
                putShort(bitsPerSample.toShort())
                put("data".toByteArray(Charsets.US_ASCII))
                putInt(dataInt)
            }.array()
        }
    }

    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    /** Real normalized RMS microphone amplitude [0f..1f] computed from live PCM frames. */
    private val _amplitude = MutableStateFlow(0f)
    val amplitude: StateFlow<Float> = _amplitude.asStateFlow()

    private val _elapsedSec = MutableStateFlow(0)
    val elapsedSec: StateFlow<Int> = _elapsedSec.asStateFlow()

    @Volatile private var recordingActive = false
    private var recordJob: Job? = null
    private var currentOutputFile: File? = null
    @Volatile private var recordedSamples = 0L

    @SuppressLint("MissingPermission")
    fun start(outputWav: File): Result<Unit> {
        if (_isRecording.value) return Result.failure(IllegalStateException("正在录音中"))
        val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT)
        if (minBuf <= 0) return Result.failure(IllegalStateException("无法初始化麦克风录音缓冲"))
        val bufferSize = maxOf(minBuf * 2, SAMPLE_RATE) // >= 0.5s buffer
        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                CHANNEL_CONFIG,
                AUDIO_FORMAT,
                bufferSize
            )
        } catch (se: SecurityException) {
            return Result.failure(IllegalStateException("需要麦克风权限才能离线录音", se))
        } catch (t: Throwable) {
            return Result.failure(t)
        }
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { recorder.release() }
            return Result.failure(IllegalStateException("麦克风初始化失败"))
        }

        outputWav.parentFile?.mkdirs()
        currentOutputFile = outputWav
        recordedSamples = 0L
        recordingActive = true
        _isRecording.value = true
        _amplitude.value = 0f
        _elapsedSec.value = 0

        recordJob = scope.launch(Dispatchers.IO) {
            val shortBuf = ShortArray(1600) // 100 ms chunks at 16 kHz
            val byteBuf = ByteArray(shortBuf.size * 2)
            try {
                FileOutputStream(outputWav).use { out ->
                    out.write(buildWavHeader(0L, SAMPLE_RATE, 1, 16))
                    recorder.startRecording()
                    val startedAt = System.currentTimeMillis()
                    while (isActive && recordingActive) {
                        val read = recorder.read(shortBuf, 0, shortBuf.size)
                        if (read > 0) {
                            var sumSq = 0.0
                            for (i in 0 until read) {
                                val s = shortBuf[i].toInt()
                                sumSq += s.toDouble() * s.toDouble()
                                byteBuf[i * 2] = (s and 0xFF).toByte()
                                byteBuf[i * 2 + 1] = ((s ushr 8) and 0xFF).toByte()
                            }
                            out.write(byteBuf, 0, read * 2)
                            recordedSamples += read.toLong()
                            val rms = sqrt(sumSq / read.toDouble()) / 12_000.0
                            _amplitude.value = rms.toFloat().coerceIn(0f, 1f)
                            _elapsedSec.value = ((System.currentTimeMillis() - startedAt) / 1000L).toInt()
                        }
                    }
                    out.flush()
                }
            } finally {
                runCatching { recorder.stop() }
                runCatching { recorder.release() }
                patchWavHeader(outputWav, recordedSamples * 2L)
                _amplitude.value = 0f
            }
        }
        return Result.success(Unit)
    }

    suspend fun stop(): Pair<File, Float>? {
        if (!_isRecording.value && recordJob == null) return null
        recordingActive = false
        recordJob?.join()
        recordJob = null
        _isRecording.value = false
        val file = currentOutputFile ?: return null
        val duration = recordedSamples.toFloat() / SAMPLE_RATE.toFloat()
        return if (file.isFile && duration >= 0.25f) file to duration else null
    }

    suspend fun cancel() {
        recordingActive = false
        recordJob?.join()
        recordJob = null
        _isRecording.value = false
        _amplitude.value = 0f
        _elapsedSec.value = 0
        currentOutputFile?.delete()
        currentOutputFile = null
    }

    private fun patchWavHeader(wavFile: File, dataBytes: Long) {
        if (!wavFile.isFile || wavFile.length() < 44L) return
        runCatching {
            RandomAccessFile(wavFile, "rw").use { raf ->
                raf.seek(0L)
                raf.write(buildWavHeader(dataBytes, SAMPLE_RATE, 1, 16))
            }
        }
    }
}
