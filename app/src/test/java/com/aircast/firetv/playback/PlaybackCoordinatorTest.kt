package com.aircast.firetv.playback

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackCoordinatorTest {

    @Test
    fun `airplay play media updates state and emits LoadAndPlay`() = runTest {
        val synced = mutableListOf<Triple<Double, Double, Boolean>>()
        val coordinator = PlaybackCoordinator { pos, dur, playing ->
            synced.add(Triple(pos, dur, playing))
        }

        val emitted = mutableListOf<PlayerCommand>()
        val job = launch {
            coordinator.commands.collect { emitted.add(it) }
        }
        testScheduler.advanceUntilIdle()

        coordinator.onPlayMedia("https://example.com/video.m3u8", 12.5)
        testScheduler.advanceUntilIdle()

        val state = coordinator.sessionState.first() as CastSessionState.PlayingMedia
        assertEquals(CastSource.AIRPLAY, state.source)
        assertEquals("https://example.com/video.m3u8", state.url)
        assertEquals(MediaKind.VIDEO, state.mediaKind)
        assertTrue(state.isPlaying)
        assertEquals(12.5, state.positionSeconds, 0.001)

        assertTrue(emitted.any { it == PlayerCommand.LoadAndPlay("https://example.com/video.m3u8", 12.5) })
        job.cancel()
    }

    @Test
    fun `airplay photo stops media and switches to ShowingPhoto`() = runTest {
        val coordinator = PlaybackCoordinator()
        coordinator.onPlayMedia("https://example.com/movie.mp4", 0.0)

        val bytes = byteArrayOf(1, 2, 3, 4)
        coordinator.onShowPhoto(bytes)

        val state = coordinator.sessionState.value as CastSessionState.ShowingPhoto
        assertEquals(CastSource.AIRPLAY, state.source)
        assertTrue(bytes.contentEquals(state.imageBytes!!))
    }

    @Test
    fun `dlna photo uri switches to ShowingPhoto with imageUrl`() = runTest {
        val coordinator = PlaybackCoordinator()
        coordinator.onDlnaPlayUri("http://192.168.1.10/photo.jpg", null)

        val state = coordinator.sessionState.value as CastSessionState.ShowingPhoto
        assertEquals(CastSource.ANDROID_DLNA, state.source)
        assertEquals("http://192.168.1.10/photo.jpg", state.imageUrl)
    }

    @Test
    fun `dlna replaces active airplay session and reports progress`() = runTest {
        val coordinator = PlaybackCoordinator()
        coordinator.onPlayMedia("https://example.com/a.mp4", 0.0)
        coordinator.onDlnaPlayUri("https://example.com/song.mp3?token=abc", null)

        val state = coordinator.sessionState.value as CastSessionState.PlayingMedia
        assertEquals(CastSource.ANDROID_DLNA, state.source)
        assertEquals(MediaKind.AUDIO, state.mediaKind)
        assertTrue(coordinator.isDlnaPlaying())

        coordinator.reportProgress(42.0, 180.0, true)
        assertEquals(42L, coordinator.getDlnaPositionSeconds())
        assertEquals(180L, coordinator.getDlnaDurationSeconds())

        coordinator.onDlnaPause()
        assertFalse(coordinator.isDlnaPlaying())

        coordinator.onDlnaStop()
        assertEquals(CastSessionState.Idle, coordinator.sessionState.value)
    }

    @Test
    fun `inferMediaKind distinguishes audio and video`() {
        assertEquals(MediaKind.AUDIO, PlaybackCoordinator.inferMediaKind("http://host/track.mp3?x=1"))
        assertEquals(MediaKind.AUDIO, PlaybackCoordinator.inferMediaKind("http://host/track.m4a"))
        assertEquals(MediaKind.VIDEO, PlaybackCoordinator.inferMediaKind("http://host/stream.m3u8"))
        assertEquals(MediaKind.VIDEO, PlaybackCoordinator.inferMediaKind("http://host/movie.mp4"))
    }

    @Test
    fun `airplay mirror start, config frame, and stop update session state`() = runTest {
        val coordinator = PlaybackCoordinator()
        val spsPps = byteArrayOf(0, 0, 0, 1, 0x67, 0x42)

        coordinator.onMirrorVideoFrame(spsPps, isConfig = true)
        coordinator.onMirrorStart(1280, 720)

        val state = coordinator.sessionState.value as CastSessionState.Mirroring
        assertEquals(1280, state.width)
        assertEquals(720, state.height)
        assertTrue(spsPps.contentEquals(coordinator.latestMirrorConfig!!))

        coordinator.onMirrorStop()
        assertEquals(CastSessionState.Idle, coordinator.sessionState.value)
    }
}
