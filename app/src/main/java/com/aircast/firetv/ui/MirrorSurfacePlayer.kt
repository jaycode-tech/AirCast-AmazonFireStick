package com.aircast.firetv.ui

import android.media.MediaCodec
import android.media.MediaFormat
import android.util.Log
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView
import com.aircast.firetv.playback.MirrorVideoPacket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.nio.ByteBuffer

private class H264MirrorDecoder(
    surface: Surface,
    width: Int,
    height: Int,
    initialConfig: ByteArray?
) {
    private val codec: MediaCodec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
    private var presentationTimeUs = 0L

    init {
        val format = MediaFormat.createVideoFormat(
            MediaFormat.MIMETYPE_VIDEO_AVC,
            width.coerceAtLeast(16),
            height.coerceAtLeast(16)
        )
        if (initialConfig != null) {
            format.setByteBuffer("csd-0", ByteBuffer.wrap(initialConfig))
        }
        codec.configure(format, surface, null, 0)
        codec.start()
    }

    @Synchronized
    fun submitFrame(data: ByteArray, isConfig: Boolean) {
        val inIdx = codec.dequeueInputBuffer(10_000)
        if (inIdx >= 0) {
            val buf = codec.getInputBuffer(inIdx)
            if (buf != null) {
                buf.clear()
                buf.put(data)
                val flags = if (isConfig) MediaCodec.BUFFER_FLAG_CODEC_CONFIG else 0
                val pts = if (isConfig) 0L else {
                    presentationTimeUs += 16_666L
                    presentationTimeUs
                }
                codec.queueInputBuffer(inIdx, 0, data.size, pts, flags)
            }
        }
        drainOutput()
    }

    private fun drainOutput() {
        val info = MediaCodec.BufferInfo()
        while (true) {
            val outIdx = codec.dequeueOutputBuffer(info, 0)
            if (outIdx >= 0) {
                codec.releaseOutputBuffer(outIdx, true)
            } else {
                break
            }
        }
    }

    @Synchronized
    fun release() {
        runCatching { codec.stop() }
        runCatching { codec.release() }
    }
}

@Composable
fun MirrorSurfacePlayer(
    width: Int,
    height: Int,
    mirrorPackets: Flow<MirrorVideoPacket>,
    initialConfigProvider: () -> ByteArray?
) {
    val scope = rememberCoroutineScope()
    var activeSurface by remember { mutableStateOf<Surface?>(null) }
    var decoder by remember { mutableStateOf<H264MirrorDecoder?>(null) }
    var feedJob by remember { mutableStateOf<Job?>(null) }

    DisposableEffect(activeSurface) {
        val surface = activeSurface
        if (surface != null) {
            runCatching {
                val newDecoder = H264MirrorDecoder(surface, width, height, initialConfigProvider())
                decoder = newDecoder
                feedJob = scope.launch(Dispatchers.Default) {
                    mirrorPackets.collect { pkt ->
                        if (!isActive) return@collect
                        runCatching {
                            newDecoder.submitFrame(pkt.annexBData, pkt.isConfig)
                        }.onFailure {
                            Log.e("MirrorSurfacePlayer", "Frame decode error", it)
                        }
                    }
                }
            }.onFailure {
                Log.e("MirrorSurfacePlayer", "Failed to init MediaCodec", it)
            }
        }
        onDispose {
            feedJob?.cancel()
            feedJob = null
            decoder?.release()
            decoder = null
        }
    }

    val safeAspect = (width.toFloat() / height.toFloat()).coerceIn(0.4f, 2.5f)
    val surfaceModifier = if (safeAspect >= 16f / 9f) {
        Modifier
            .fillMaxWidth()
            .aspectRatio(safeAspect)
    } else {
        Modifier
            .fillMaxHeight()
            .aspectRatio(safeAspect)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        AndroidView(
            modifier = surfaceModifier,
            factory = { ctx ->
                SurfaceView(ctx).apply {
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) {
                            activeSurface = holder.surface
                        }

                        override fun surfaceChanged(
                            holder: SurfaceHolder,
                            format: Int,
                            w: Int,
                            h: Int
                        ) {
                            activeSurface = holder.surface
                        }

                        override fun surfaceDestroyed(holder: SurfaceHolder) {
                            activeSurface = null
                        }
                    })
                }
            }
        )
    }
}
