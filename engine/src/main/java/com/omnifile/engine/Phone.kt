package com.omnifile.engine

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The phone's own media encoder, driven through Media3. */
@OptIn(UnstableApi::class) object Phone {
    lateinit var app: Context
    /** Turned off for the rest of the session once FFmpeg fails to get frames out of this phone's encoder. */
    @Volatile var direct = true

    fun toH264(src: File, out: File, kbps: Int, work: Work, label: String) {
        val thread = HandlerThread("encode").apply { start() }; val h = Handler(thread.looper); val done = CountDownLatch(1); var error: Exception? = null; var t: Transformer? = null; var seen = 0
        try {
            h.post { try {
                val enc = DefaultEncoderFactory.Builder(app).setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(kbps * 1000).build()).build()
                t = Transformer.Builder(app).setLooper(thread.looper).setVideoMimeType(MimeTypes.VIDEO_H264).setEncoderFactory(enc).addListener(object : Transformer.Listener {
                    override fun onCompleted(c: Composition, r: ExportResult) { done.countDown() }
                    override fun onError(c: Composition, r: ExportResult, e: ExportException) { error = e; done.countDown() }
                }).build().also { it.start(MediaItem.fromUri(android.net.Uri.fromFile(src)), out.path) }
            } catch (e: Exception) { error = e; done.countDown() } }
            while (!done.await(200, TimeUnit.MILLISECONDS)) { h.post { t?.let { val p = ProgressHolder(); if (it.getProgress(p) == Transformer.PROGRESS_STATE_AVAILABLE) seen = p.progress } }; work.progress(seen / 100f, label) }
        } catch (e: Throwable) { h.post { t?.cancel() }; throw e } finally { thread.quitSafely() }
        error?.let { throw EngineException("The phone's encoder couldn't make this video.", it) }
    }
}
