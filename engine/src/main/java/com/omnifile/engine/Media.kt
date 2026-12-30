package com.omnifile.engine

import com.antonkarpenko.ffmpegkit.FFmpegKit
import com.antonkarpenko.ffmpegkit.FFprobeKit
import com.antonkarpenko.ffmpegkit.ReturnCode
import java.io.File
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

data class MediaInfo(val seconds: Double, val width: Int, val height: Int, val fps: Double, val videoCodec: String?, val audioCodec: String?, val bitrate: Long, val sampleRate: Int, val channels: Int, val tags: Map<String, String>, val rotation: Int) { val hasVideo get() = videoCodec != null; val hasAudio get() = audioCodec != null }

object Ffmpeg {
    /** Runs FFmpeg with real progress from its own statistics. [seconds] is the expected output length. */
    fun run(args: List<String>, seconds: Double, work: Work, label: String = "Processing") {
        work.check(); val done = CountDownLatch(1); var last = 0.0
        val s = FFmpegKit.executeWithArgumentsAsync((listOf("-hide_banner", "-nostdin") + args).toTypedArray(), { done.countDown() }, { }, { st -> last = st.time.toDouble() / 1000 })
        try { while (!done.await(120, TimeUnit.MILLISECONDS)) { if (seconds > 0) work.progress((last / seconds).toFloat().coerceIn(0f, .99f), label) else work.check() } }
        catch (e: Throwable) { FFmpegKit.cancel(s.sessionId); done.await(3, TimeUnit.SECONDS); throw e }
        if (!ReturnCode.isSuccess(s.returnCode)) { val log = s.allLogsAsString.orEmpty(); throw EngineException(explain(log), RuntimeException(log.takeLast(1500))) }
    }
    private fun explain(log: String): String = when {
        "No space left" in log -> "There isn't enough free space for the result."
        "Invalid data found" in log || "moov atom not found" in log -> "This file is damaged or incomplete, so it can't be processed."
        "Unknown encoder" in log || "Encoder not found" in log -> "This build has no encoder for that format."
        "does not contain any stream" in log || "matches no streams" in log -> "This file doesn't have the track that's needed."
        else -> "The media engine couldn't process this file: " + (log.lines().lastOrNull { it.contains("rror") }?.trim()?.take(160) ?: "unknown reason")
    }
    fun probe(f: File): MediaInfo? = runCatching {
        val i = FFprobeKit.getMediaInformation(f.path).mediaInformation ?: return null
        val v = i.streams.firstOrNull { it.type == "video" && it.allProperties?.optJSONObject("disposition")?.optInt("attached_pic") != 1 }; val a = i.streams.firstOrNull { it.type == "audio" }
        fun rate(s: String?) = s?.split('/')?.let { (it[0].toDoubleOrNull() ?: 0.0) / (it.getOrNull(1)?.toDoubleOrNull()?.takeIf { d -> d > 0 } ?: 1.0) } ?: 0.0
        val tags = LinkedHashMap<String, String>(); i.tags?.let { t -> t.keys().forEach { k -> tags[k.lowercase()] = t.optString(k) } }
        // Ogg and Opus keep their tags on the sound track instead of the file.
        a?.tags?.let { t -> t.keys().forEach { k -> tags.putIfAbsent(k.lowercase(), t.optString(k)) } }
        val rot = v?.allProperties?.optJSONArray("side_data_list")?.let { l -> (0 until l.length()).firstNotNullOfOrNull { l.optJSONObject(it)?.optInt("rotation", 0)?.takeIf { r -> r != 0 } } } ?: 0
        val w = v?.width?.toInt() ?: 0; val h = v?.height?.toInt() ?: 0
        MediaInfo(i.duration?.toDoubleOrNull() ?: 0.0, if (rot % 180 != 0) h else w, if (rot % 180 != 0) w else h, rate(v?.averageFrameRate), v?.codec, a?.codec, i.bitrate?.toLongOrNull() ?: 0, a?.sampleRate?.toIntOrNull() ?: 0, a?.allProperties?.optInt("channels") ?: 0, tags, rot)
    }.getOrNull()
}

object Media {
    /** VP9 stores which kind of colour it holds. Left to itself this FFmpeg marks some films as RGB, which no player accepts, so the kind is always stated. */
    private const val BT709 = "setparams=colorspace=bt709:color_primaries=bt709:color_trc=bt709:range=tv"
    private val COLOURS = listOf("-colorspace", "bt709", "-color_primaries", "bt709", "-color_trc", "bt709", "-color_range", "tv")
    private fun n(v: Double) = String.format(Locale.US, "%.3f", v)
    /** H.264 through the phone's own encoder; MPEG-4 in software when a device refuses the size or has none. */
    private fun h264(kbps: Int) = listOf("-c:v", "h264_mediacodec", "-b:v", "${kbps}k", "-g", "60", "-pix_fmt", "yuv420p")
    private fun mpeg4(kbps: Int) = listOf("-c:v", "mpeg4", "-vtag", "mp4v", "-b:v", "${kbps * 3 / 2}k", "-pix_fmt", "yuv420p")
    fun kbpsFor(w: Int, h: Int, fps: Double, level: String): Int { val px = maxOf(w * h, 1); val f = if (fps > 40) 1.5 else 1.0; val bpp = when (level) { "low" -> 1.1; "medium" -> 2.2; "high" -> 4.4; else -> 7.0 }; return (px / 1000.0 * bpp * f).toInt().coerceIn(250, 40000) }

    private fun withVideo(pre: List<String>, kbps: Int, post: List<String>, out: File, secs: Double, work: Work, label: String): String {
        val vp = out.extension == "webm"
        val tries = if (vp) listOf("VP9" to listOf("-c:v", "libvpx-vp9", "-b:v", "${kbps * 7 / 10}k", "-deadline", "realtime", "-cpu-used", "8", "-row-mt", "1", "-pix_fmt", "yuv420p") + COLOURS) else if (out.extension in setOf("mpg")) listOf("MPEG-2" to listOf("-c:v", "mpeg2video", "-b:v", "${kbps * 2}k")) else if (out.extension == "wmv") listOf("WMV 8" to listOf("-c:v", "wmv2", "-b:v", "${kbps * 2}k")) else if (out.extension == "ogv") listOf("Theora" to listOf("-c:v", "libtheora", "-b:v", "${kbps}k")) else if (out.extension == "avi") listOf("MPEG-4, software" to mpeg4(kbps)) else (if (Phone.direct) listOf("H.264, hardware" to h264(kbps)) else emptyList()) + listOf("H.264" to emptyList(), "MPEG-4, software" to mpeg4(kbps))
        var err: Throwable? = null
        for ((name, enc) in tries) try { out.delete(); if (enc.isEmpty()) { twoStep(pre, kbps, post, out, secs, work, label); return name }; Ffmpeg.run(pre + enc + post + out.path, secs, work, label); if (out.length() > 0 && Ffmpeg.probe(out)?.hasVideo == true) return name; if (name == "H.264, hardware") Phone.direct = false } catch (e: EngineException) { android.util.Log.w("route", "$name failed: ${e.cause?.message}"); err = e }
        throw err ?: EngineException("The video couldn't be encoded on this phone.")
    }
    /** FFmpeg does the editing into a near-lossless file, then Android's own encoder makes the H.264. Used where FFmpeg can't drive the phone's encoder. */
    private fun twoStep(pre: List<String>, kbps: Int, post: List<String>, out: File, secs: Double, work: Work, label: String) {
        val mid = work.temp("mp4"); val made = work.temp("mp4")
        try { Ffmpeg.run(pre + listOf("-c:v", "mpeg4", "-q:v", "2", "-pix_fmt", "yuv420p") + post + mid.path, secs, work.slice(0f, .5f), label); Phone.toH264(mid, made, kbps, work.slice(.5f, 1f), label)
            if (Ffmpeg.probe(made)?.videoCodec != "h264") fail("The phone's encoder didn't produce a video.")
            if (out.extension == "mp4") { made.copyTo(out, true) } else Ffmpeg.run(listOf("-y", "-i", made.path, "-map", "0", "-c", "copy", out.path), secs, work, label)
        } finally { mid.delete(); made.delete() }
    }
    private fun audioFor(ext: String, kbps: Int): List<String> = when (ext) {
        "mp3" -> listOf("-c:a", "libmp3lame", "-b:a", "${kbps}k"); "wav" -> listOf("-c:a", "pcm_s16le"); "aiff" -> listOf("-c:a", "pcm_s16be", "-f", "aiff"); "flac" -> listOf("-c:a", "flac"); "ogg", "ogv" -> listOf("-c:a", "libvorbis", "-q:a", "${when { kbps < 80 -> 1; kbps < 120 -> 3; kbps < 170 -> 4; kbps < 224 -> 6; kbps < 300 -> 8; else -> 9 }}")
        "opus", "webm" -> listOf("-c:a", "libopus", "-ar", "48000", "-b:a", "${minOf(kbps, 256)}k"); "wma", "wmv" -> listOf("-c:a", "wmav2", "-b:a", "${kbps}k"); "mpg" -> listOf("-c:a", "mp2", "-b:a", "192k"); "alac" -> listOf("-c:a", "alac"); else -> listOf("-c:a", "aac", "-b:a", "${kbps}k")
    }
    private fun even(maxSide: Int) = if (maxSide > 0) "scale='if(gte(iw,ih),min($maxSide,iw),-2)':'if(gte(iw,ih),-2,min($maxSide,ih))':flags=bicubic,scale=trunc(iw/2)*2:trunc(ih/2)*2" else "scale=trunc(iw/2)*2:trunc(ih/2)*2"

    fun convertVideo(src: File, out: File, level: String, maxSide: Int, fps: Int, kbpsOverride: Int, work: Work): String {
        val i = Ffmpeg.probe(src) ?: fail("This video is damaged and can't be read."); if (!i.hasVideo) fail("This file has no video track.")
        if (level == "original" && maxSide == 0 && fps == 0 && out.extension in setOf("mp4", "mov", "mkv")) {
            // Same pictures in a new container, when the container accepts them.
            try { Ffmpeg.run(listOf("-y", "-i", src.path, "-map", "0:v:0", "-map", "0:a?", "-c", "copy", "-movflags", "+faststart", out.path), i.seconds, work, "Copying"); if (Ffmpeg.probe(out)?.hasVideo == true) return "Copied without re-encoding" } catch (_: EngineException) { }
        }
        val k = if (maxSide > 0) minOf(1.0, maxSide.toDouble() / maxOf(i.width, i.height)) else 1.0
        val kb = if (kbpsOverride > 0) kbpsOverride else minOf(kbpsFor((i.width * k).toInt(), (i.height * k).toInt(), if (fps > 0) fps.toDouble() else i.fps, level), if (i.bitrate > 0 && level != "high" && level != "original") (i.bitrate / 1000).toInt().coerceAtLeast(250) else Int.MAX_VALUE)
        val post = listOf("-vf", even(maxSide) + if (out.extension == "webm") ":out_color_matrix=bt709:out_range=tv,$BT709" else "") + (if (fps > 0) listOf("-r", "$fps") else emptyList()) + (if (i.hasAudio) audioFor(out.extension, if (level == "low") 96 else 160) else listOf("-an")) + (if (out.extension in setOf("mp4", "mov", "m4v")) listOf("-movflags", "+faststart") else emptyList())
        return withVideo(listOf("-y", "-i", src.path, "-map", "0:v:0", "-map", "0:a:0?"), kb, post, out, i.seconds, work, "Encoding") + ", about $kb kbps"
    }
    fun toAudio(src: File, out: File, kbps: Int, sampleRate: Int, channels: Int, work: Work, filter: String? = null, start: Double = 0.0, end: Double = 0.0) {
        val i = Ffmpeg.probe(src) ?: fail("This file is damaged and can't be read."); if (!i.hasAudio) fail("This file has no sound track.")
        val codec = if (out.extension == "m4a" && kbps == 0) "alac" else out.extension
        Ffmpeg.run(listOf("-y") + (if (start > 0) listOf("-ss", n(start)) else emptyList()) + (if (end > 0) listOf("-to", n(end)) else emptyList()) + listOf("-i", src.path, "-vn", "-map", "0:a:0") + (filter?.let { listOf("-af", it) } ?: emptyList()) + audioFor(codec, if (kbps > 0) kbps else 192) + (if (sampleRate > 0 && codec !in setOf("opus")) listOf("-ar", "$sampleRate") else emptyList()) + (if (channels > 0) listOf("-ac", "$channels") else emptyList()) + out.path, if (end > 0) end - start else i.seconds, work, "Encoding")
    }
    /** Fits a video under a size by working out the bitrate from its length, then checks the result and corrects once. */
    fun fitVideo(src: File, out: File, targetBytes: Long, work: Work): String {
        val i = Ffmpeg.probe(src) ?: fail("This video can't be read."); val secs = i.seconds.coerceAtLeast(1.0); val audio = if (i.hasAudio) 80 else 0
        var kb = (targetBytes * 8 / 1000 / secs * .92 - audio).toInt(); if (kb < 60) fail("A ${secs.toInt()} second video can't fit in ${formatSize(targetBytes)}. Try a larger size or trim it first.")
        val side = when { kb < 350 -> 480; kb < 900 -> 854; kb < 2500 -> 1280; else -> 0 }
        // Hardware encoders overshoot at low rates, so each retry also gives them fewer pixels and frames to spend bits on.
        var s = side; var fps = 0
        repeat(4) { t -> convertVideo(src, out, "medium", s, fps, kb.coerceAtLeast(40), work.slice(t / 4f, (t + 1) / 4f)); if (out.length() <= targetBytes) return "About $kb kbps" + (if (s > 0) ", up to $s px" else "") + (if (fps > 0) ", $fps frames a second" else ""); kb = (kb * .85 * targetBytes / out.length()).toInt(); s = when { s == 0 -> 1280; s > 854 -> 854; s > 480 -> 480; s > 320 -> 320; else -> 240 }; if (s <= 480) fps = 15 }
        fail("This phone's encoder can't get the video under ${formatSize(targetBytes)}. The closest it reached was ${formatSize(out.length())}.")
    }
    /** VP9 in software, which holds rates far below what a phone's own encoder accepts. [sound] is in kbps; 0 leaves the sound out. */
    fun tinyVideo(src: File, out: File, kbps: Int, side: Int, fps: Int, sound: Int, work: Work) { val i = Ffmpeg.probe(src) ?: fail("This video can't be read.")
        Ffmpeg.run(listOf("-y", "-i", src.path, "-map", "0:v:0") + (if (sound > 0) listOf("-map", "0:a:0?") else emptyList()) + listOf("-vf", "scale='if(gte(iw,ih),min($side,iw),-2)':'if(gte(iw,ih),-2,min($side,ih))':flags=area,scale=max(2\\,trunc(iw/2)*2):max(2\\,trunc(ih/2)*2):out_color_matrix=bt709:out_range=tv,$BT709", "-r", "${minOf(fps.toDouble(), if (i.fps > 0) i.fps else 30.0)}", "-c:v", "libvpx-vp9", "-b:v", "${kbps}k", "-deadline", "good", "-cpu-used", "4", "-row-mt", "1", "-g", "9999", "-pix_fmt", "yuv420p") + COLOURS + (if (sound > 0) listOf("-c:a", "libopus", "-ar", "48000", "-ac", "1", "-b:a", "${sound}k", "-frame_duration", "60") else listOf("-an")) + listOf("-map_metadata", "-1", "-map_chapters", "-1", "-fflags", "+bitexact", out.path), i.seconds, work, "Encoding") }
    /** Opus with one channel, down to a few hundred bits a second. */
    fun tinyAudio(src: File, out: File, bits: Int, work: Work) { val i = Ffmpeg.probe(src) ?: fail("This sound can't be read."); if (!i.hasAudio) fail("This file has no sound track.")
        Ffmpeg.run(listOf("-y", "-i", src.path, "-vn", "-map", "0:a:0", "-c:a", "libopus", "-ar", "48000", "-ac", "1", "-b:a", "$bits", "-frame_duration", "60", "-map_metadata", "-1", "-fflags", "+bitexact", "-flags:a", "+bitexact", out.path), i.seconds, work, "Encoding") }
    fun mergeAudio(src: List<File>, out: File, kbps: Int, work: Work) {
        val secs = src.sumOf { Ffmpeg.probe(it)?.seconds ?: 0.0 }
        Ffmpeg.run(listOf("-y") + src.flatMap { listOf("-i", it.path) } + listOf("-filter_complex", src.indices.joinToString("") { "[$it:a:0]aresample=44100,aformat=sample_fmts=fltp:channel_layouts=stereo[a$it];" } + src.indices.joinToString("") { "[a$it]" } + "concat=n=${src.size}:v=0:a=1[o]", "-map", "[o]") + audioFor(out.extension, kbps) + out.path, secs, work, "Joining")
    }
    fun setTags(src: File, out: File, tags: Map<String, String>, work: Work) = Ffmpeg.run(listOf("-y", "-i", src.path, "-map", "0", "-c", "copy") + tags.flatMap { listOf("-metadata", "${it.key}=${it.value}") } + out.path, 0.0, work)
    fun stripTags(src: File, out: File, work: Work) = Ffmpeg.run(listOf("-y", "-i", src.path, "-map", "0:v?", "-map", "0:a?", "-map_metadata", "-1", "-map_chapters", "-1", "-c", "copy") + (if (out.extension in setOf("mp4", "mov", "m4a")) listOf("-movflags", "+faststart") else emptyList()) + out.path, 0.0, work)

    /** Peaks from 0 to 1 for drawing a waveform. */
    fun waveform(src: File, points: Int, work: Work): FloatArray {
        val pcm = work.temp("pcm")
        try {
            val secs = (Ffmpeg.probe(src)?.seconds ?: 0.0).coerceAtLeast(.1); val rate = (points * 40 / secs).toInt().coerceIn(200, 8000)
            Ffmpeg.run(listOf("-y", "-i", src.path, "-vn", "-ac", "1", "-ar", "$rate", "-f", "s16le", pcm.path), secs, work, "Reading sound")
            val total = pcm.length() / 2; if (total == 0L) return FloatArray(points); val out = FloatArray(points)
            pcm.inputStream().buffered(1 shl 16).use { s -> var i = 0L; while (true) { val a = s.read(); val b = s.read(); if (b < 0) break; val v = Math.abs(((b shl 8) or a).toShort().toInt()) / 32768f; val k = (i++ * points / total).toInt().coerceIn(0, points - 1); if (v > out[k]) out[k] = v } }
            val m = out.max().coerceAtLeast(.02f); for (k in out.indices) out[k] = out[k] / m; return out
        } finally { pcm.delete() }
    }
    fun frames(src: File, count: Int, height: Int, dir: File, work: Work): List<File> { val i = Ffmpeg.probe(src) ?: return emptyList(); dir.mkdirs(); Ffmpeg.run(listOf("-y", "-i", src.path, "-vf", "fps=${n(count / i.seconds.coerceAtLeast(.5))},scale=-2:$height", "-frames:v", "$count", "-q:v", "5", File(dir, "f%03d.jpg").path), i.seconds, work, "Reading frames"); return dir.listFiles().orEmpty().filter { it.name.startsWith("f") }.sorted() }

    // ----- timeline

    @kotlinx.serialization.Serializable data class Clip(val path: String, val start: Double, val end: Double, val speed: Float = 1f, val volume: Float = 1f, val reverse: Boolean = false, val rotate: Int = 0, val brightness: Float = 0f, val contrast: Float = 1f, val saturation: Float = 1f, val filter: String = "", val crop: List<Float> = emptyList(), val still: Boolean = false) { val length get() = (end - start) / speed }
    /** Text or a picture shown over the film. x and y are the centre, 0 to 1. Text is drawn by the app into [path], so any script works. */
    @kotlinx.serialization.Serializable data class Overlay(val path: String, val start: Double, val end: Double, val x: Float = .5f, val y: Float = .5f, val width: Float = .6f, val label: String = "", val animate: String = "fade", val text: Boolean = false, val color: Int = -1)
    @kotlinx.serialization.Serializable data class Music(val path: String, val at: Double = 0.0, val from: Double = 0.0, val volume: Float = .8f)
    @kotlinx.serialization.Serializable data class Project(val clips: List<Clip>, val overlays: List<Overlay> = emptyList(), val music: List<Music> = emptyList(), val transition: String = "", val transitionSec: Double = .5, val width: Int = 0, val height: Int = 0, val fps: Int = 30, val muteOriginal: Boolean = false) {
        val seconds get() = clips.sumOf { it.length } - (if (transition.isNotEmpty()) transitionSec * (clips.size - 1).coerceAtLeast(0) else 0.0)
    }

    fun render(p: Project, out: File, level: String, kbps: Int, work: Work): String {
        if (p.clips.isEmpty()) fail("Add a clip first.")
        val first = Ffmpeg.probe(File(p.clips[0].path)) ?: fail("The first clip can't be read.")
        var w = p.width.takeIf { it > 0 } ?: first.width; var h = p.height.takeIf { it > 0 } ?: first.height
        if (p.width == 0 && p.clips[0].rotate % 180 != 0) { val t = w; w = h; h = t }
        w = (w / 2 * 2).coerceAtLeast(64); h = (h / 2 * 2).coerceAtLeast(64)
        val args = ArrayList<String>().apply { add("-y") }; val g = StringBuilder(); var idx = 0
        p.clips.forEachIndexed { k, c ->
            val info = Ffmpeg.probe(File(c.path)) ?: fail("Clip ${k + 1} can't be read.")
            if (c.still) args.addAll(listOf("-loop", "1", "-t", n(c.end - c.start), "-i", c.path)) else args.addAll(listOf("-ss", n(c.start), "-t", n(c.end - c.start), "-i", c.path))
            val i = idx++; val v = ArrayList<String>()
            if (c.crop.size == 4) v.add("crop=iw*${c.crop[2]}:ih*${c.crop[3]}:iw*${c.crop[0]}:ih*${c.crop[1]}")
            when ((c.rotate % 360 + 360) % 360) { 90 -> v.add("transpose=1"); 180 -> v.add("hflip,vflip"); 270 -> v.add("transpose=2") }
            if (c.reverse) v.add("reverse")
            v.add("setpts=(PTS-STARTPTS)/${c.speed}"); v.add("fps=${p.fps}"); v.add("scale=$w:$h:force_original_aspect_ratio=decrease"); v.add("pad=$w:$h:(ow-iw)/2:(oh-ih)/2"); v.add("setsar=1")
            if (c.brightness != 0f || c.contrast != 1f || c.saturation != 1f) v.add("eq=brightness=${c.brightness}:contrast=${c.contrast}:saturation=${c.saturation}")
            when (c.filter) { "mono" -> v.add("hue=s=0"); "warm" -> v.add("colorbalance=rs=.12:bs=-.12:rm=.06:bm=-.06"); "cool" -> v.add("colorbalance=rs=-.1:bs=.14:rm=-.05:bm=.06"); "vintage" -> v.add("curves=preset=vintage"); "fade" -> v.add("curves=all='0/.12 1/.92',eq=saturation=.75") }
            v.add("format=yuv420p"); g.append("[$i:v:0]${v.joinToString(",")}[v$k];")
            val len = n(c.length)
            if (info.hasAudio && !c.still && !p.muteOriginal) { val a = ArrayList<String>(); if (c.reverse) a.add("areverse"); a.add("asetpts=PTS-STARTPTS"); var s = c.speed; while (s > 2f) { a.add("atempo=2"); s /= 2 }; while (s < .5f) { a.add("atempo=0.5"); s *= 2 }; if (s != 1f) a.add("atempo=$s"); a.add("volume=${c.volume}"); a.add("aresample=44100,aformat=sample_fmts=fltp:channel_layouts=stereo,apad,atrim=0:$len"); g.append("[$i:a:0]${a.joinToString(",")}[a$k];") }
            else g.append("anullsrc=r=44100:cl=stereo,atrim=0:$len,aformat=sample_fmts=fltp[a$k];")
        }
        var vl = "v0"; var al = "a0"
        if (p.clips.size > 1) {
            if (p.transition.isEmpty()) { g.append(p.clips.indices.joinToString("") { "[v$it][a$it]" } + "concat=n=${p.clips.size}:v=1:a=1[vc][ac];"); vl = "vc"; al = "ac" }
            else { var at = 0.0; val d = p.transitionSec; for (k in 1 until p.clips.size) { at += p.clips[k - 1].length - d; if (at < 0) fail("Clip $k is shorter than the transition."); g.append("[$vl][v$k]xfade=transition=${p.transition}:duration=${n(d)}:offset=${n(at)}[x$k];[$al][a$k]acrossfade=d=${n(d)}[y$k];"); vl = "x$k"; al = "y$k" } }
        }
        p.overlays.forEachIndexed { k, o ->
            val i = idx++; val len = o.end - o.start; args.addAll(listOf("-loop", "1", "-t", n(len), "-i", o.path)); val f = minOf(.35, len / 3)
            g.append("[$i:v:0]scale=${(w * o.width).toInt() / 2 * 2}:-1,format=rgba${if (o.animate != "none") ",fade=in:st=0:d=${n(f)}:alpha=1,fade=out:st=${n(len - f)}:d=${n(f)}:alpha=1" else ""},setpts=PTS-STARTPTS+${n(o.start)}/TB[o$k];")
            val y = if (o.animate == "rise") "H*${o.y}-h/2+max(0\\,(${n(o.start + f)}-t)*120)" else "H*${o.y}-h/2"
            g.append("[$vl][o$k]overlay=x='W*${o.x}-w/2':y='$y':enable='between(t,${n(o.start)},${n(o.end)})':eof_action=pass[w$k];"); vl = "w$k"
        }
        if (p.music.isNotEmpty()) {
            p.music.forEachIndexed { k, m -> val i = idx++; args.addAll(listOf("-ss", n(m.from), "-i", m.path)); val ms = (m.at * 1000).toLong(); g.append("[$i:a:0]aresample=44100,aformat=sample_fmts=fltp:channel_layouts=stereo,volume=${m.volume},adelay=$ms|$ms[m$k];") }
            g.append("[$al]" + p.music.indices.joinToString("") { "[m$it]" } + "amix=inputs=${p.music.size + 1}:duration=first:normalize=0[am];"); al = "am"
        }
        g.append("[$vl]format=yuv420p${if (out.extension == "webm") ",$BT709" else ""}[vout]"); val kb = if (kbps > 0) kbps else kbpsFor(w, h, p.fps.toDouble(), level)
        return withVideo(args + listOf("-filter_complex", g.toString(), "-map", "[vout]", "-map", "[$al]"), kb, audioFor(out.extension, 160) + listOf("-t", n(p.seconds)) + (if (out.extension in setOf("mp4", "mov")) listOf("-movflags", "+faststart") else emptyList()), out, p.seconds, work, "Rendering") + ", $w × $h"
    }
}
