package com.omnifile.engine

import java.io.File
import java.io.RandomAccessFile
import java.util.zip.ZipFile

/** Result of looking inside a file. [mismatch] is true when the contents disagree with the name. */
data class Detection(val format: Format, val bySignature: Boolean, val mismatch: Boolean)

/** Finds the real format from the file's bytes first and its name second. */
object Detector {
    fun detect(file: File, displayName: String = file.name): Detection {
        val named = Formats.byExtension(displayName)
        if (!file.isFile || file.length() == 0L) return Detection(named ?: Formats["txt"], false, false)
        val head = ByteArray(minOf(65536L, file.length()).toInt())
        RandomAccessFile(file, "r").use { it.readFully(head) }
        val id = signature(file, head)
        if (id != null) {
            val found = Formats[id]
            // A container that the name narrows down further (tgz inside gz, raw inside tiff).
            val refined = when {
                id == "gz" || id == "bz2" || id == "xz" || id == "zst" -> if (named?.id == "tgz") named else found
                id == "tiff" && named?.id in setOf("raw", "dng") -> named!!
                id == "mp4" && named?.id in setOf("m4a", "mov", "3gp", "heic", "avif") -> named!!
                id == "wmv" && named?.id == "wma" -> named
                id == "ogg" && named?.id in setOf("opus", "ogv") -> named!!
                id == "pdf" && named?.id == "ai" -> named
                id == "docx" && named?.id in setOf("docm", "dotx") -> named!!
                id == "xlsx" && named?.id in setOf("xlsm", "xlsb") -> named!!
                id == "pptx" && named?.id == "pptm" -> named
                id == "zip" && named?.id in setOf("jar", "apk", "vsdx", "numbers", "key", "pages", "xps") -> named!!
                id == "xml" && named?.id in setOf("svg", "html") -> named!!
                else -> found
            }
            return Detection(refined, true, named != null && named.id != refined.id)
        }
        if (looksLikeText(head)) {
            val textual = if (displayName.endsWith(".ts", true)) Formats["tsx"] else named?.takeIf { it.family == Family.CODE && it.id != "sqlite" || it.id in TEXT_LIKE }
            val f = textual ?: sniffText(head)
            return Detection(f, false, named != null && named.id != f.id && f.id != "tsx")
        }
        // Binary with no known signature: only trust names that have no signature of their own.
        val f = named?.takeIf { it.id in NO_SIGNATURE } ?: Formats.unknown
        return Detection(f, false, named != null && named.id != f.id)
    }

    private val TEXT_LIKE = setOf("csv", "tsv", "dif", "rtf", "eml", "obj", "stl", "dxf", "svg", "step", "eps", "gltf")
    private val NO_SIGNATURE = setOf("stl", "raw", "mpg", "ts", "mp3", "aac", "step", "numbers", "key", "pst", "bin", "azw3")

    private fun ByteArray.at(off: Int, vararg v: Int) = size >= off + v.size && v.indices.all { this[off + it].toInt() and 0xff == v[it] }
    private fun ByteArray.str(off: Int, s: String) = size >= off + s.length && s.indices.all { this[off + it].toInt() == s[it].code }

    private fun signature(file: File, b: ByteArray): String? = when {
        b.str(0, "%PDF-") || String(b, 0, minOf(1024, b.size), Charsets.ISO_8859_1).contains("%PDF-") -> "pdf"
        b.at(0, 0x50, 0x4B, 3, 4) || b.at(0, 0x50, 0x4B, 5, 6) -> zipKind(file)
        b.at(0, 0xD0, 0xCF, 0x11, 0xE0, 0xA1, 0xB1, 0x1A, 0xE1) -> oleKind(file)
        b.at(0, 0xFF, 0xD8, 0xFF) -> "jpg"
        b.at(0, 0x89, 0x50, 0x4E, 0x47) -> "png"
        b.str(0, "GIF8") -> "gif"
        b.str(0, "RIFF") && b.str(8, "WEBP") -> "webp"
        b.str(0, "RIFF") && b.str(8, "WAVE") -> "wav"
        b.str(0, "RIFF") && b.str(8, "AVI ") -> "avi"
        b.str(0, "RIFF") && b.str(8, "RMID") -> "midi"
        b.str(0, "BM") && b.size > 30 && b.at(6, 0, 0, 0, 0) -> "bmp"
        b.at(0, 0x49, 0x49, 0x2A, 0) || b.at(0, 0x4D, 0x4D, 0, 0x2A) -> "tiff"
        b.str(0, "8BPS") -> "psd"
        b.at(0, 0, 0, 1, 0) && b.size > 6 && b[4].toInt() in 1..64 -> "ico"
        b.at(0, 0, 0, 0, 0x0C, 0x6A, 0x50, 0x20, 0x20) || b.at(0, 0xFF, 0x4F, 0xFF, 0x51) -> "jp2"
        b.str(4, "ftyp") -> ftyp(b)
        b.str(4, "moov") || b.str(4, "mdat") || b.str(4, "wide") -> "mov"
        b.at(0, 0x1A, 0x45, 0xDF, 0xA3) -> if (String(b, 0, minOf(200, b.size), Charsets.ISO_8859_1).contains("webm")) "webm" else "mkv"
        b.str(0, "FLV") -> "flv"
        b.at(0, 0x30, 0x26, 0xB2, 0x75) -> "wmv"
        b.at(0, 0, 0, 1, 0xBA) || b.at(0, 0, 0, 1, 0xB3) -> "mpg"
        b.size > 376 && b.at(0, 0x47) && b.at(188, 0x47) && b.at(376, 0x47) -> "ts"
        b.size > 580 && b.at(4, 0x47) && b.at(196, 0x47) && b.at(388, 0x47) -> "ts"
        b.at(0, 6, 0x0E, 0x2B, 0x34) -> "mxf"
        b.str(0, "ID3") || b.at(0, 0xFF, 0xFB) || b.at(0, 0xFF, 0xF3) || b.at(0, 0xFF, 0xF2) -> "mp3"
        b.at(0, 0xFF, 0xF1) || b.at(0, 0xFF, 0xF9) -> "aac"
        b.str(0, "fLaC") -> "flac"
        b.str(0, "OggS") -> String(b, 0, minOf(200, b.size), Charsets.ISO_8859_1).let { if ("OpusHead" in it) "opus" else if ("theora" in it) "ogv" else "ogg" }
        b.str(0, "FORM") && (b.str(8, "AIFF") || b.str(8, "AIFC")) -> "aiff"
        b.str(0, "#!AMR") -> "amr"
        b.str(0, "MThd") -> "midi"
        b.str(0, "Rar!") -> "rar"
        b.at(0, 0x37, 0x7A, 0xBC, 0xAF, 0x27, 0x1C) -> "7z"
        b.at(0, 0x1F, 0x8B) -> "gz"
        b.str(0, "BZh") -> "bz2"
        b.at(0, 0xFD, 0x37, 0x7A, 0x58, 0x5A) -> "xz"
        b.at(0, 0x28, 0xB5, 0x2F, 0xFD) -> "zst"
        b.str(257, "ustar") -> "tar"
        b.str(32769, "CD001") -> "iso"
        b.str(0, "MSCF") -> "cab"
        b.str(0, "SQLite format 3") -> "sqlite"
        b.str(0, "MZ") -> "exe"
        b.str(0, "AC10") -> "dwg"
        b.str(0, "glTF") -> "gltf"
        b.str(0, "!BDN") -> "pst"
        b.str(128, "DICM") -> "dicom"
        b.str(60, "BOOKMOBI") -> if (Formats.byExtension(file.name)?.id == "azw3") "azw3" else "mobi"
        b.str(0, "{\\rtf") -> "rtf"
        b.str(0, "%!PS") || b.at(0, 0xC5, 0xD0, 0xD3, 0xC6) -> "eps"
        b.str(0, "ISO-10303-21") -> "step"
        isBinaryStl(file, b) -> "stl"
        else -> null
    }

    private fun isBinaryStl(f: File, b: ByteArray): Boolean {
        if (b.size < 84) return false
        val n = (b[80].toLong() and 0xff) or ((b[81].toLong() and 0xff) shl 8) or ((b[82].toLong() and 0xff) shl 16) or ((b[83].toLong() and 0xff) shl 24)
        return n > 0 && f.length() == 84 + n * 50
    }

    private fun ftyp(b: ByteArray): String {
        val brand = String(b, 8, 4, Charsets.ISO_8859_1).trim().lowercase()
        return when {
            brand in setOf("heic", "heix", "heim", "heis", "mif1", "msf1", "hevc") -> "heic"
            brand in setOf("avif", "avis") -> "avif"
            brand == "qt" -> "mov"
            brand in setOf("m4a", "m4b") -> "m4a"
            brand.startsWith("3g") -> "3gp"
            else -> "mp4"
        }
    }

    private fun zipKind(file: File): String = runCatching {
        ZipFile(file).use { z ->
            val mt = z.getEntry("mimetype")?.takeIf { it.size < 200 }?.let { z.getInputStream(it).readBytes().toString(Charsets.UTF_8).trim() }
            when {
                mt == "application/epub+zip" -> "epub"
                mt?.contains("opendocument.text") == true -> "odt"
                mt?.contains("opendocument.spreadsheet") == true -> "ods"
                mt?.contains("opendocument.presentation") == true -> "odp"
                z.getEntry("word/document.xml") != null -> "docx"
                z.getEntry("xl/workbook.bin") != null -> "xlsb"
                z.getEntry("xl/workbook.xml") != null -> "xlsx"
                z.getEntry("ppt/presentation.xml") != null -> "pptx"
                z.getEntry("visio/document.xml") != null -> "vsdx"
                z.getEntry("AndroidManifest.xml") != null -> "apk"
                z.getEntry("META-INF/MANIFEST.MF") != null -> "jar"
                else -> "zip"
            }
        }
    }.getOrDefault("zip")

    private fun oleKind(file: File): String = runCatching {
        org.apache.poi.poifs.filesystem.POIFSFileSystem(file, true).use { fs ->
            val names = fs.root.entryNames
            when {
                "WordDocument" in names -> "doc"
                "Workbook" in names || "Book" in names -> "xls"
                "PowerPoint Document" in names -> "ppt"
                names.any { it.startsWith("__substg1.0_") } -> "msg"
                "VisioDocument" in names -> "vsdx"
                "EncryptedPackage" in names -> Formats.byExtension(file.name)?.id ?: "docx"
                else -> "bin"
            }
        }
    }.getOrElse { Formats.byExtension(file.name)?.id ?: "bin" }

    fun looksLikeText(b: ByteArray): Boolean {
        if (b.at(0, 0xFF, 0xFE) || b.at(0, 0xFE, 0xFF) || b.at(0, 0xEF, 0xBB, 0xBF)) return true
        val n = minOf(b.size, 8192)
        var odd = 0
        for (i in 0 until n) { val c = b[i].toInt() and 0xff; if (c == 0) return false; if (c < 9 || c in 14..31 && c != 27) odd++ }
        return odd * 50 < n
    }

    private fun sniffText(b: ByteArray): Format {
        val t = String(b, 0, minOf(b.size, 4096), Charsets.UTF_8).trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        val low = t.take(600).lowercase()
        return Formats[when {
            low.startsWith("<!doctype html") || low.startsWith("<html") -> "html"
            "<svg" in low -> "svg"
            low.startsWith("<?xml") -> "xml"
            (t.startsWith("{") || t.startsWith("[")) && t.contains('"') -> "json"
            low.startsWith("begin:vcard") -> "vcf"
            low.startsWith("begin:vcalendar") -> "ics"
            low.startsWith("solid ") && "facet" in low -> "stl"
            Regex("(?m)^(from|received|mime-version|return-path): ").find(low)?.range?.first in 0..300 && "subject:" in low -> "eml"
            else -> "txt"
        }]
    }
}
