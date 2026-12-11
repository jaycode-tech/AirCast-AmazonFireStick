package com.aircast.firetv.playback

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaFormat
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.nio.ByteBuffer

class AirPlayAudioPlayer {

    private var scope: CoroutineScope? = null
    private var workerJob: Job? = null
    private var frameChannel: Channel<ByteArray>? = null

    private var codec: MediaCodec? = null
    private var audioTrack: AudioTrack? = null
    private var trackSampleRate: Int = DEFAULT_SAMPLE_RATE
    private var trackChannels: Int = DEFAULT_CHANNELS
    private var compressionType: Int = 8
    @Volatile
    private var currentVolume: Float = 1.0f

    private fun createAudioTrack(sampleRate: Int, channels: Int): AudioTrack {
        val channelMask = if (channels == 1) {
            AudioFormat.CHANNEL_OUT_MONO
        } else {
            AudioFormat.CHANNEL_OUT_STEREO
        }
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            channelMask,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(8192)

        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(channelMask)
                    .build()
            )
            .setBufferSizeInBytes(minBuf * 4)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build().apply {
                setVolume(currentVolume)
                play()
            }
    }

    @Synchronized
    fun start(ct: Int) {
        stop()
        compressionType = ct
        trackSampleRate = DEFAULT_SAMPLE_RATE
        trackChannels = DEFAULT_CHANNELS
        val channel = Channel<ByteArray>(capacity = 128, onBufferOverflow = BufferOverflow.DROP_OLDEST)
        frameChannel = channel

        audioTrack = createAudioTrack(trackSampleRate, trackChannels)

        if (ct == 4 || ct == 8) {
            runCatching {
                val format = MediaFormat.createAudioFormat(
                    MediaFormat.MIMETYPE_AUDIO_AAC,
                    DEFAULT_SAMPLE_RATE,
                    DEFAULT_CHANNELS
                ).apply {
                    val csd0 = if (ct == 8) {
                        byteArrayOf(0xF8.toByte(), 0xE8.toByte(), 0x50, 0x00)
                    } else {
                        byteArrayOf(0x12, 0x10)
                    }
                    setByteBuffer("csd-0", ByteBuffer.wrap(csd0))
                }
                val decoder = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
                decoder.configure(format, null, null, 0)
                decoder.start()
                codec = decoder
                Log.i(TAG, "Started AAC decoder (ct=$ct)")
            }.onFailure {
                Log.e(TAG, "Failed to start AAC MediaCodec for ct=$ct", it)
            }
        } else {
            Log.i(TAG, "Started audio player (ct=$ct)")
        }

        val newScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = newScope
        workerJob = newScope.launch {
            var ptsUs = 0L
            val info = MediaCodec.BufferInfo()
            for (frame in channel) {
                if (!isActive) break
                val activeCodec = codec
                if (activeCodec == null) {
                    if (compressionType == 1) {
                        audioTrack?.write(frame, 0, frame.size)
                    }
                    continue
                }

                runCatching {
                    val inIdx = activeCodec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val inBuf = activeCodec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            inBuf.clear()
                            inBuf.put(frame)
                            val frameUs = if (compressionType == 8) 10_884L else 23_219L
                            ptsUs += frameUs
                            activeCodec.queueInputBuffer(inIdx, 0, frame.size, ptsUs, 0)
                        }
                    }

                    while (true) {
                        val outIdx = activeCodec.dequeueOutputBuffer(info, 0)
                        if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                            val outFmt = activeCodec.outputFormat
                            val sr = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            val ch = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            Log.i(TAG, "AAC output format changed: sampleRate=$sr channels=$ch")
                            if (sr != trackSampleRate || ch != trackChannels) {
                                trackSampleRate = sr
                                trackChannels = ch
                                runCatching { audioTrack?.pause(); audioTrack?.flush(); audioTrack?.release() }
                                audioTrack = createAudioTrack(sr, ch)
                            }
                        } else if (outIdx >= 0) {
                            val outBuf = activeCodec.getOutputBuffer(outIdx)
                            if (outBuf != null && info.size > 0) {
                                outBuf.position(info.offset)
                                outBuf.limit(info.offset + info.size)
                                val pcm = ByteArray(info.size)
                                outBuf.get(pcm)
                                audioTrack?.write(pcm, 0, pcm.size)
                            }
                            activeCodec.releaseOutputBuffer(outIdx, false)
                        } else {
                            break
                        }
                    }
                }.onFailure {
                    Log.e(TAG, "Audio decode error", it)
                }
            }
        }
    }

    fun submitFrame(frameBytes: ByteArray) {
        frameChannel?.trySend(frameBytes)
    }

    fun setVolume(linearGain: Float) {
        currentVolume = linearGain.coerceIn(0f, 1f)
        runCatching { audioTrack?.setVolume(currentVolume) }
    }

    @Synchronized
    fun stop() {
        frameChannel?.close()
        frameChannel = null
        workerJob?.cancel()
        workerJob = null
        scope?.cancel()
        scope = null
        runCatching { codec?.stop() }
        runCatching { codec?.release() }
        codec = null
        runCatching { audioTrack?.pause() }
        runCatching { audioTrack?.flush() }
        runCatching { audioTrack?.release() }
        audioTrack = null
    }

    companion object {
        private const val TAG = "AirPlayAudioPlayer"
        private const val DEFAULT_SAMPLE_RATE = 44100
        private const val DEFAULT_CHANNELS = 2
    }
}
