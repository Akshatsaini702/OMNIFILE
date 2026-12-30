package com.omnifile.engine

/** Broad kind of file. Drives colour, icon and which workspace opens it. */
enum class Family(val label: String) {
    PDF("PDF"), DOC("Documents"), SHEET("Sheets"), SLIDE("Slides"), IMAGE("Images"), VIDEO("Video"),
    AUDIO("Audio"), ARCHIVE("Archives"), CODE("Code"), OTHER("Other")
}

/** How far a capability really goes. PARTIAL always comes with a [Format.note] saying what is missing. */
enum class Support { FULL, PARTIAL, NONE }

data class Format(
    val id: String, val name: String, val ext: List<String>, val mime: String, val family: Family,
    val view: Support, val edit: Support, val note: String = "",
) {
    val label get() = id.uppercase()
}

/** Every format OmniFile knows. Adding one is a line here plus, optionally, an adapter that names its id. */
object Formats {
    // id | name | extensions | mime | family | view | edit | what to know
    private const val TABLE = """
pdf|PDF document|pdf|application/pdf|PDF|F|F|
docx|Word document|docx|application/vnd.openxmlformats-officedocument.wordprocessingml.document|DOC|F|F|Text boxes and charts are kept in the file but not shown.
docm|Word document with macros|docm|application/vnd.ms-word.document.macroEnabled.12|DOC|F|F|Macros are kept and never run.
dotx|Word template|dotx|application/vnd.openxmlformats-officedocument.wordprocessingml.template|DOC|F|F|
doc|Word 97-2003 document|doc,dot|application/msword|DOC|P|N|Text only. Convert to DOCX to edit.
odt|OpenDocument text|odt|application/vnd.oasis.opendocument.text|DOC|P|N|Text, headings and lists. Convert to DOCX to edit.
rtf|Rich text|rtf|application/rtf|DOC|P|N|Text only. Convert to DOCX to edit.
epub|EPUB book|epub|application/epub+zip|DOC|F|N|
mobi|Mobipocket book|mobi,prc|application/x-mobipocket-ebook|DOC|P|N|Text of books without copy protection.
azw3|Kindle book|azw,azw3|application/vnd.amazon.ebook|DOC|N|N|Details only. Kindle books are usually copy protected.
xps|XPS document|xps,oxps|application/vnd.ms-xpsdocument|DOC|P|N|Text only.
xlsx|Excel workbook|xlsx|application/vnd.openxmlformats-officedocument.spreadsheetml.sheet|SHEET|F|F|Charts are kept in the file but not shown.
xlsm|Excel workbook with macros|xlsm|application/vnd.ms-excel.sheet.macroEnabled.12|SHEET|F|F|Macros are kept and never run.
xls|Excel 97-2003 workbook|xls|application/vnd.ms-excel|SHEET|F|F|
xlsb|Excel binary workbook|xlsb|application/vnd.ms-excel.sheet.binary.macroEnabled.12|SHEET|N|N|Details only.
ods|OpenDocument spreadsheet|ods,ots|application/vnd.oasis.opendocument.spreadsheet|SHEET|P|N|Values only. Convert to XLSX to edit.
csv|Comma-separated values|csv|text/csv|SHEET|F|F|
tsv|Tab-separated values|tsv,tab|text/tab-separated-values|SHEET|F|F|
dif|Data interchange|dif|application/x-dif|SHEET|P|N|Shown as text.
numbers|Apple Numbers|numbers|application/vnd.apple.numbers|SHEET|P|N|Shows the preview image saved in the file.
pptx|PowerPoint presentation|pptx,ppsx|application/vnd.openxmlformats-officedocument.presentationml.presentation|SLIDE|F|F|Charts, SmartArt and animations are kept in the file but not shown.
pptm|PowerPoint with macros|pptm|application/vnd.ms-powerpoint.presentation.macroEnabled.12|SLIDE|F|F|Macros are kept and never run.
ppt|PowerPoint 97-2003|ppt,pps|application/vnd.ms-powerpoint|SLIDE|P|N|Slide text only.
odp|OpenDocument presentation|odp|application/vnd.oasis.opendocument.presentation|SLIDE|P|N|Slide text only.
key|Apple Keynote|key|application/vnd.apple.keynote|SLIDE|P|N|Shows the preview image saved in the file.
pages|Apple Pages|pages|application/vnd.apple.pages|DOC|P|N|Shows the preview image saved in the file.
jpg|JPEG image|jpg,jpeg,jfif|image/jpeg|IMAGE|F|F|
png|PNG image|png|image/png|IMAGE|F|F|
webp|WebP image|webp|image/webp|IMAGE|F|F|
heic|HEIF photo|heic,heif|image/heic|IMAGE|F|F|Edits export to JPG, PNG or WebP.
avif|AVIF image|avif|image/avif|IMAGE|F|F|Needs Android 12 or later. Edits export to JPG, PNG or WebP.
gif|GIF image|gif|image/gif|IMAGE|F|P|Editing works on the first frame.
bmp|Bitmap image|bmp,dib|image/bmp|IMAGE|F|F|
tiff|TIFF image|tif,tiff|image/tiff|IMAGE|F|F|Opens the first page.
ico|Icon|ico|image/x-icon|IMAGE|F|F|
svg|SVG drawing|svg|image/svg+xml|IMAGE|F|P|Edits as code, or as a picture once converted.
raw|Camera raw|cr2,nef,arw,raf,orf,rw2|image/x-raw|IMAGE|P|N|Shows the preview the camera saved in the file.
dng|DNG raw photo|dng|image/x-adobe-dng|IMAGE|F|P|Edits export to JPG, PNG or WebP.
psd|Photoshop document|psd,psb|image/vnd.adobe.photoshop|IMAGE|P|P|Opens the merged picture. Layers are not shown or saved.
jp2|JPEG 2000 image|jp2,j2k,jpf|image/jp2|IMAGE|F|P|Edits export to JPG, PNG or WebP.
ai|Illustrator file|ai|application/illustrator|IMAGE|P|N|Opens the PDF copy that Illustrator saves inside.
eps|Encapsulated PostScript|eps,ps|application/postscript|IMAGE|N|N|Details only. No PostScript engine is included.
mp4|MP4 video|mp4,m4v|video/mp4|VIDEO|F|F|
mov|QuickTime video|mov,qt|video/quicktime|VIDEO|F|F|
mkv|Matroska video|mkv|video/x-matroska|VIDEO|F|F|
webm|WebM video|webm|video/webm|VIDEO|F|F|
avi|AVI video|avi|video/x-msvideo|VIDEO|P|F|Plays after a quick conversion.
wmv|Windows Media video|wmv,asf|video/x-ms-wmv|VIDEO|P|F|Plays after a quick conversion.
flv|Flash video|flv|video/x-flv|VIDEO|F|F|
3gp|3GP video|3gp,3g2|video/3gpp|VIDEO|F|F|
mpg|MPEG video|mpg,mpeg,vob|video/mpeg|VIDEO|P|F|Plays after a quick conversion.
ts|MPEG transport stream|mts,m2ts,ts|video/mp2t|VIDEO|F|F|
mxf|MXF video|mxf|application/mxf|VIDEO|P|F|Plays after a quick conversion.
ogv|Ogg video|ogv|video/ogg|VIDEO|P|F|Plays after a quick conversion.
mp3|MP3 audio|mp3|audio/mpeg|AUDIO|F|F|
wav|WAV audio|wav|audio/wav|AUDIO|F|F|
flac|FLAC audio|flac|audio/flac|AUDIO|F|F|
aac|AAC audio|aac|audio/aac|AUDIO|F|F|
m4a|MPEG-4 audio|m4a,m4b,alac|audio/mp4|AUDIO|F|F|
ogg|Ogg Vorbis audio|ogg,oga|audio/ogg|AUDIO|F|F|
opus|Opus audio|opus|audio/opus|AUDIO|F|F|
wma|Windows Media audio|wma|audio/x-ms-wma|AUDIO|P|F|Plays after a quick conversion.
aiff|AIFF audio|aif,aiff|audio/aiff|AUDIO|P|F|Plays after a quick conversion.
amr|AMR audio|amr|audio/amr|AUDIO|F|F|
midi|MIDI music|mid,midi|audio/midi|AUDIO|F|N|Plays with the phone's own instruments.
zip|ZIP archive|zip|application/zip|ARCHIVE|F|P|Create, open and extract. Files inside open as copies.
rar|RAR archive|rar|application/vnd.rar|ARCHIVE|P|N|RAR4 opens. RAR5 does not. RAR can't be created.
7z|7-Zip archive|7z|application/x-7z-compressed|ARCHIVE|F|P|Create, open and extract.
tar|TAR archive|tar|application/x-tar|ARCHIVE|F|P|Create, open and extract.
tgz|Compressed TAR|tgz,tar.gz,tbz2,tar.bz2,txz,tar.xz,tzst,tar.zst|application/gzip|ARCHIVE|F|P|Create, open and extract.
gz|GZIP file|gz|application/gzip|ARCHIVE|F|N|
bz2|BZIP2 file|bz2|application/x-bzip2|ARCHIVE|F|N|
xz|XZ file|xz|application/x-xz|ARCHIVE|F|N|
zst|Zstandard file|zst|application/zstd|ARCHIVE|F|N|
iso|Disc image|iso|application/x-iso9660-image|ARCHIVE|F|N|ISO 9660 and Joliet discs.
cab|Cabinet archive|cab|application/vnd.ms-cab-compressed|ARCHIVE|N|N|Details only.
txt|Plain text|txt,text,log,ini,env,conf,properties,gitignore|text/plain|CODE|F|F|
md|Markdown|md,markdown|text/markdown|CODE|F|F|
html|Web page|html,htm,xhtml|text/html|CODE|F|F|Scripts are never run.
tex|LaTeX source|tex|application/x-tex|CODE|F|F|
json|JSON data|json|application/json|CODE|F|F|
jsonl|JSON lines|jsonl,ndjson|application/jsonl|CODE|F|F|
yaml|YAML data|yaml,yml|application/yaml|CODE|F|F|
xml|XML data|xml|application/xml|CODE|F|F|
toml|TOML config|toml|application/toml|CODE|F|F|
sql|SQL script|sql|application/sql|CODE|F|F|Scripts are never run.
js|JavaScript|js,mjs,jsx|text/javascript|CODE|F|F|
tsx|TypeScript|tsx,mts,cts|text/typescript|CODE|F|F|
py|Python|py|text/x-python|CODE|F|F|
java|Java|java|text/x-java|CODE|F|F|
kt|Kotlin|kt,kts|text/x-kotlin|CODE|F|F|
c|C and C++|c,cpp,cc,h,hpp|text/x-c|CODE|F|F|
css|Style sheet|css,scss,less|text/css|CODE|F|F|
php|PHP|php|text/x-php|CODE|F|F|
go|Go|go|text/x-go|CODE|F|F|
rs|Rust|rs|text/x-rust|CODE|F|F|
sh|Shell script|sh,bash,bat,cmd,ps1|text/x-shellscript|CODE|F|F|Scripts are never run.
sqlite|SQLite database|db,sqlite,sqlite3|application/vnd.sqlite3|CODE|F|N|Browse tables. Read only.
stl|STL model|stl|model/stl|OTHER|F|N|
obj|OBJ model|obj|model/obj|OTHER|F|N|Shape only, without materials.
dxf|DXF drawing|dxf|image/vnd.dxf|OTHER|P|N|Lines, polylines, circles and arcs of text DXF files.
gltf|glTF model|gltf,glb|model/gltf-binary|OTHER|N|N|Details only.
dwg|AutoCAD drawing|dwg|image/vnd.dwg|OTHER|N|N|Details only. Reading DWG needs a paid library.
step|STEP model|step,stp,iges,igs,ifc,3ds,fbx,dgn,dwf,blend|application/octet-stream|OTHER|N|N|Details only.
vsdx|Visio drawing|vsdx,vsd|application/vnd.visio|OTHER|N|N|Details only.
eml|Email message|eml|message/rfc822|OTHER|F|N|
msg|Outlook message|msg|application/vnd.ms-outlook|OTHER|P|N|Sender, subject and text.
pst|Outlook mailbox|pst|application/vnd.ms-outlook-pst|OTHER|N|N|Details only.
vcf|Contact card|vcf|text/vcard|CODE|F|F|
ics|Calendar file|ics|text/calendar|CODE|F|F|
dicom|Medical image|dcm,dicom|application/dicom|OTHER|P|N|Header details only. Not for diagnosis.
apk|Android app|apk|application/vnd.android.package-archive|OTHER|P|N|Details and permissions. Never installed or run.
jar|Java archive|jar|application/java-archive|ARCHIVE|F|N|Browse only. Never run.
exe|Windows program|exe,dll,msi|application/x-msdownload|OTHER|N|N|Details only. Never run.
bin|Unknown data|bin,dat,pdb|application/octet-stream|OTHER|P|N|Shows the first bytes.
"""
    val all: List<Format> = TABLE.trim().lines().map { l ->
        val p = l.split('|')
        fun s(x: String) = when (x) { "F" -> Support.FULL; "P" -> Support.PARTIAL; else -> Support.NONE }
        Format(p[0], p[1], p[2].split(','), p[3], Family.valueOf(p[4]), s(p[5]), s(p[6]), p.getOrElse(7) { "" })
    }
    private val byId = all.associateBy { it.id }
    private val byExt = HashMap<String, Format>().apply { all.forEach { f -> f.ext.forEach { putIfAbsent(it, f) } } }
    val unknown = byId.getValue("bin")
    operator fun get(id: String): Format = byId[id] ?: unknown
    fun find(id: String): Format? = byId[id]
    fun byExtension(name: String): Format? {
        val n = name.lowercase()
        Regex("\\.(tar\\.(gz|bz2|xz|zst))$").find(n)?.let { return byId["tgz"] }
        val e = n.substringAfterLast('.', "")
        if (e.isEmpty()) return null
        return byExt[e]
    }
}
