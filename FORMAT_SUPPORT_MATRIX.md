# Format support

Version 0.10.0. Written by `scripts/format-matrix.py` from the app's own format table and the last emulator run, so it can't drift from the code.

| Status | Meaning | Formats |
|---|---|---|
| Verified | A real sample was opened on the Android 14 emulator, and the format is offered for viewing and editing without a known gap | 39 |
| Partial | A real sample was opened, but viewing or editing is limited. The last column says how | 25 |
| Experimental | The code handles it, but no real sample was tested | 41 |
| Unsupported | Only file details are shown | 10 |

No format has been tested on a physical phone. "Verified" describes the samples that were used, not every file of that type.

"Converts to" lists only routes that were run and whose result was reopened and checked. "Compressed" marks types with a checked result from the compression run. "–" means not tested, or not offered.

## PDF

| Format | Extensions | Status | Opens | Edits | Converts to | Compressed | What to know |
|---|---|---|---|---|---|---|---|
| PDF document | pdf | Verified | Yes | Yes | DOCX, HTML, JPG, MD, ODT, PNG, PPTX, TXT, WEBP, XLSX | Yes |  |

## Documents

| Format | Extensions | Status | Opens | Edits | Converts to | Compressed | What to know |
|---|---|---|---|---|---|---|---|
| Word document | docx | Verified | Yes | Yes | HTML, JPG, MD, ODT, PDF, PNG, PPTX, TXT, WEBP, XLSX | Yes | Text boxes and charts are kept in the file but not shown. |
| Word document with macros | docm | Verified | Yes | Yes | DOCX, HTML, JPG, MD, ODT, PDF, PNG, PPTX, TXT, WEBP, XLSX | – | Macros are kept and never run. |
| Word template | dotx | Experimental | Yes | Yes | – | – |  |
| Word 97-2003 document | doc, dot | Partial | Partly | No | DOCX, HTML, JPG, MD, ODT, PDF, PNG, PPTX, TXT, WEBP, XLSX | – | Text only. Convert to DOCX to edit. |
| OpenDocument text | odt | Partial | Partly | No | DOCX, HTML, JPG, MD, PDF, PNG, PPTX, TXT, WEBP, XLSX | – | Text, headings and lists. Convert to DOCX to edit. |
| Rich text | rtf | Partial | Partly | No | DOCX, HTML, JPG, MD, ODT, PDF, PNG, PPTX, TXT, WEBP, XLSX | – | Text only. Convert to DOCX to edit. |
| EPUB book | epub | Partial | Yes | No | DOCX, HTML, JPG, MD, ODT, PDF, PNG, PPTX, TXT, WEBP, XLSX | – |  |
| Mobipocket book | mobi, prc | Experimental | Partly | No | – | – | Text of books without copy protection. |
| Kindle book | azw, azw3 | Unsupported | No | No | – | – | Details only. Kindle books are usually copy protected. |
| XPS document | xps, oxps | Experimental | Partly | No | – | – | Text only. |
| Apple Pages | pages | Experimental | Partly | No | – | – | Shows the preview image saved in the file. |

## Sheets

| Format | Extensions | Status | Opens | Edits | Converts to | Compressed | What to know |
|---|---|---|---|---|---|---|---|
| Excel workbook | xlsx | Verified | Yes | Yes | CSV, DOCX, HTML, JPG, JSON, JSONL, MD, ODS, ODT, PDF, PNG, PPTX, TSV, TXT, WEBP, XML, YAML | – | Charts are kept in the file but not shown. |
| Excel workbook with macros | xlsm | Experimental | Yes | Yes | – | – | Macros are kept and never run. |
| Excel 97-2003 workbook | xls | Verified | Yes | Yes | CSV, DOCX, HTML, JPG, JSON, JSONL, MD, ODS, ODT, PDF, PNG, PPTX, TSV, TXT, WEBP, XLSX, XML, YAML | – |  |
| Excel binary workbook | xlsb | Unsupported | No | No | – | – | Details only. |
| OpenDocument spreadsheet | ods, ots | Partial | Partly | No | CSV, DOCX, HTML, JPG, JSON, JSONL, MD, ODT, PDF, PNG, PPTX, TSV, TXT, WEBP, XLSX, XML, YAML | – | Values only. Convert to XLSX to edit. |
| Comma-separated values | csv | Verified | Yes | Yes | DOCX, HTML, JPG, JSON, JSONL, MD, ODS, PDF, PNG, PPTX, TSV, TXT, WEBP, XLSX, XML, YAML | – |  |
| Tab-separated values | tsv, tab | Experimental | Yes | Yes | – | – |  |
| Data interchange | dif | Experimental | Partly | No | – | – | Shown as text. |
| Apple Numbers | numbers | Experimental | Partly | No | – | – | Shows the preview image saved in the file. |

## Slides

| Format | Extensions | Status | Opens | Edits | Converts to | Compressed | What to know |
|---|---|---|---|---|---|---|---|
| PowerPoint presentation | pptx, ppsx | Verified | Yes | Yes | DOCX, HTML, JPG, MD, ODT, PDF, PNG, TXT, WEBP, XLSX | Yes | Charts, SmartArt and animations are kept in the file but not shown. |
| PowerPoint with macros | pptm | Verified | Yes | Yes | DOCX, HTML, JPG, MD, ODT, PDF, PNG, PPTX, TXT, WEBP, XLSX | – | Macros are kept and never run. |
| PowerPoint 97-2003 | ppt, pps | Partial | Partly | No | DOCX, HTML, MD, ODT, PDF, TXT | Yes | Slide text only. |
| OpenDocument presentation | odp | Partial | Partly | No | DOCX, HTML, MD, ODT, PDF, TXT | – | Slide text only. |
| Apple Keynote | key | Experimental | Partly | No | – | – | Shows the preview image saved in the file. |

## Images

| Format | Extensions | Status | Opens | Edits | Converts to | Compressed | What to know |
|---|---|---|---|---|---|---|---|
| JPEG image | jpg, jpeg, jfif | Verified | Yes | Yes | BMP, GIF, ICO, JP2, PDF, PNG, TIFF, WEBP | Yes |  |
| PNG image | png | Verified | Yes | Yes | BMP, GIF, ICO, JP2, JPG, PDF, TIFF, WEBP | Yes |  |
| WebP image | webp | Verified | Yes | Yes | BMP, GIF, ICO, JP2, JPG, PDF, PNG, TIFF | Yes |  |
| HEIF photo | heic, heif | Verified | Yes | Yes | BMP, GIF, ICO, JP2, JPG, PDF, PNG, TIFF, WEBP | Yes | Edits export to JPG, PNG or WebP. |
| AVIF image | avif | Verified | Yes | Yes | BMP, GIF, ICO, JP2, JPG, PDF, PNG, TIFF, WEBP | – | Needs Android 12 or later. Edits export to JPG, PNG or WebP. |
| GIF image | gif | Partial | Yes | Partly | BMP, ICO, JP2, JPG, MP4, PDF, PNG, TIFF, WEBP | Yes | Editing works on the first frame. |
| Bitmap image | bmp, dib | Verified | Yes | Yes | GIF, ICO, JP2, JPG, PDF, PNG, TIFF, WEBP | Yes |  |
| TIFF image | tif, tiff | Verified | Yes | Yes | BMP, GIF, ICO, JP2, JPG, PDF, PNG, WEBP | – | Opens the first page. |
| Icon | ico | Verified | Yes | Yes | BMP, GIF, JP2, JPG, PDF, PNG, TIFF, WEBP | – |  |
| SVG drawing | svg | Partial | Yes | Partly | BMP, GIF, ICO, JP2, JPG, PDF, PNG, TIFF, WEBP | – | Edits as code, or as a picture once converted. |
| Camera raw | cr2, nef, arw, raf, orf, rw2 | Experimental | Partly | No | – | – | Shows the preview the camera saved in the file. |
| DNG raw photo | dng | Experimental | Yes | Partly | – | – | Edits export to JPG, PNG or WebP. |
| Photoshop document | psd, psb | Partial | Partly | Partly | BMP, GIF, ICO, JP2, JPG, PDF, PNG, TIFF, WEBP | – | Opens the merged picture. Layers are not shown or saved. |
| JPEG 2000 image | jp2, j2k, jpf | Partial | Yes | Partly | BMP, GIF, ICO, JPG, PDF, PNG, TIFF, WEBP | – | Edits export to JPG, PNG or WebP. |
| Illustrator file | ai | Experimental | Partly | No | – | – | Opens the PDF copy that Illustrator saves inside. |
| Encapsulated PostScript | eps, ps | Unsupported | No | No | – | – | Details only. No PostScript engine is included. |

## Video

| Format | Extensions | Status | Opens | Edits | Converts to | Compressed | What to know |
|---|---|---|---|---|---|---|---|
| MP4 video | mp4, m4v | Verified | Yes | Yes | AAC, AIFF, AVI, FLAC, GIF, M4A, MKV, MOV, MP3, MPG, OGG, OPUS, WAV, WEBM, WMA, WMV | Yes |  |
| QuickTime video | mov, qt | Verified | Yes | Yes | AAC, AIFF, FLAC, GIF, M4A, MP3, MP4, OGG, OPUS, WAV, WMA | – |  |
| Matroska video | mkv | Verified | Yes | Yes | AAC, AIFF, FLAC, GIF, M4A, MP3, MP4, OGG, OPUS, WAV, WMA | – |  |
| WebM video | webm | Verified | Yes | Yes | AAC, AIFF, AVI, FLAC, GIF, M4A, MKV, MOV, MP3, MP4, MPG, OGG, OPUS, WAV, WMA, WMV | – |  |
| AVI video | avi | Partial | Partly | Yes | AAC, AIFF, FLAC, GIF, M4A, MP3, MP4, OGG, OPUS, WAV, WMA | – | Plays after a quick conversion. |
| Windows Media video | wmv, asf | Partial | Partly | Yes | AAC, AIFF, FLAC, GIF, M4A, MP3, MP4, OGG, OPUS, WAV, WMA | – | Plays after a quick conversion. |
| Flash video | flv | Verified | Yes | Yes | AAC, AIFF, FLAC, GIF, M4A, MP3, MP4, OGG, OPUS, WAV, WMA | – |  |
| 3GP video | 3gp, 3g2 | Verified | Yes | Yes | AAC, AIFF, FLAC, GIF, M4A, MP3, MP4, OGG, OPUS, WAV, WMA | – |  |
| MPEG video | mpg, mpeg, vob | Partial | Partly | Yes | AAC, AIFF, FLAC, GIF, M4A, MP3, MP4, OGG, OPUS, WAV, WMA | – | Plays after a quick conversion. |
| MPEG transport stream | mts, m2ts, ts | Verified | Yes | Yes | AAC, AIFF, FLAC, GIF, M4A, MP3, MP4, OGG, OPUS, WAV, WMA | – |  |
| MXF video | mxf | Experimental | Partly | Yes | – | – | Plays after a quick conversion. |
| Ogg video | ogv | Experimental | Partly | Yes | – | – | Plays after a quick conversion. |

## Audio

| Format | Extensions | Status | Opens | Edits | Converts to | Compressed | What to know |
|---|---|---|---|---|---|---|---|
| MP3 audio | mp3 | Verified | Yes | Yes | AAC, AIFF, FLAC, M4A, OGG, OPUS, WAV, WMA | Yes |  |
| WAV audio | wav | Verified | Yes | Yes | AAC, AIFF, FLAC, M4A, MP3, OGG, OPUS, WMA | Yes |  |
| FLAC audio | flac | Verified | Yes | Yes | AAC, AIFF, M4A, MP3, OGG, OPUS, WAV, WMA | – |  |
| AAC audio | aac | Verified | Yes | Yes | AIFF, FLAC, M4A, MP3, OGG, OPUS, WAV, WMA | – |  |
| MPEG-4 audio | m4a, m4b, alac | Verified | Yes | Yes | AAC, AIFF, FLAC, MP3, OGG, OPUS, WAV, WMA | – |  |
| Ogg Vorbis audio | ogg, oga | Verified | Yes | Yes | AAC, AIFF, FLAC, M4A, MP3, OPUS, WAV, WMA | – |  |
| Opus audio | opus | Verified | Yes | Yes | AAC, AIFF, FLAC, M4A, MP3, OGG, WAV, WMA | – |  |
| Windows Media audio | wma | Partial | Partly | Yes | AAC, AIFF, FLAC, M4A, MP3, OGG, OPUS, WAV | – | Plays after a quick conversion. |
| AIFF audio | aif, aiff | Partial | Partly | Yes | AAC, FLAC, M4A, MP3, OGG, OPUS, WAV, WMA | – | Plays after a quick conversion. |
| AMR audio | amr | Experimental | Yes | Yes | – | – |  |
| MIDI music | mid, midi | Experimental | Yes | No | – | – | Plays with the phone's own instruments. |

## Archives

| Format | Extensions | Status | Opens | Edits | Converts to | Compressed | What to know |
|---|---|---|---|---|---|---|---|
| ZIP archive | zip | Partial | Yes | Partly | 7Z, TAR, TGZ | Yes | Create, open and extract. Files inside open as copies. |
| RAR archive | rar | Experimental | Partly | No | – | – | RAR4 opens. RAR5 does not. RAR can't be created. |
| 7-Zip archive | 7z | Partial | Yes | Partly | TAR, TGZ, ZIP | – | Create, open and extract. |
| TAR archive | tar | Experimental | Yes | Partly | 7Z, TGZ, ZIP | – | Create, open and extract. |
| Compressed TAR | tgz, tar.gz, tbz2, tar.bz2, txz, tar.xz, tzst, tar.zst | Partial | Yes | Partly | – | – | Create, open and extract. |
| GZIP file | gz | Experimental | Yes | No | – | – |  |
| BZIP2 file | bz2 | Experimental | Yes | No | – | – |  |
| XZ file | xz | Experimental | Yes | No | – | – |  |
| Zstandard file | zst | Experimental | Yes | No | – | – |  |
| Disc image | iso | Partial | Yes | No | 7Z, TAR, TGZ, ZIP | – | ISO 9660 and Joliet discs. |
| Cabinet archive | cab | Unsupported | No | No | – | – | Details only. |
| Java archive | jar | Experimental | Yes | No | – | – | Browse only. Never run. |

## Code

| Format | Extensions | Status | Opens | Edits | Converts to | Compressed | What to know |
|---|---|---|---|---|---|---|---|
| Plain text | txt, text, log, ini, env, conf, properties, gitignore | Verified | Yes | Yes | DOCX, HTML, JPG, MD, ODT, PDF, PNG, PPTX, WEBP, XLSX | – |  |
| Markdown | md, markdown | Verified | Yes | Yes | DOCX, HTML, ODT, PDF, TXT | – |  |
| Web page | html, htm, xhtml | Verified | Yes | Yes | DOCX, JPG, MD, ODT, PDF, PNG, PPTX, TXT, WEBP, XLSX | Yes | Scripts are never run. |
| LaTeX source | tex | Experimental | Yes | Yes | – | – |  |
| JSON data | json | Verified | Yes | Yes | CSV, JSONL, TXT, XML, YAML | Yes |  |
| JSON lines | jsonl, ndjson | Experimental | Yes | Yes | – | – |  |
| YAML data | yaml, yml | Verified | Yes | Yes | JSON, TXT, XML | – |  |
| XML data | xml | Verified | Yes | Yes | JSON, TXT, YAML | – |  |
| TOML config | toml | Verified | Yes | Yes | DOCX, HTML, MD, ODT, PDF, TXT | – |  |
| SQL script | sql | Experimental | Yes | Yes | – | – | Scripts are never run. |
| JavaScript | js, mjs, jsx | Experimental | Yes | Yes | – | – |  |
| TypeScript | tsx, mts, cts | Experimental | Yes | Yes | – | – |  |
| Python | py | Verified | Yes | Yes | DOCX, HTML, MD, ODT, PDF, TXT | – |  |
| Java | java | Experimental | Yes | Yes | – | – |  |
| Kotlin | kt, kts | Verified | Yes | Yes | DOCX, HTML, MD, ODT, PDF, TXT | – |  |
| C and C++ | c, cpp, cc, h, hpp | Experimental | Yes | Yes | – | – |  |
| Style sheet | css, scss, less | Experimental | Yes | Yes | – | – |  |
| PHP | php | Experimental | Yes | Yes | – | – |  |
| Go | go | Experimental | Yes | Yes | – | – |  |
| Rust | rs | Experimental | Yes | Yes | – | – |  |
| Shell script | sh, bash, bat, cmd, ps1 | Experimental | Yes | Yes | – | – | Scripts are never run. |
| SQLite database | db, sqlite, sqlite3 | Partial | Yes | No | – | – | Browse tables. Read only. |
| Contact card | vcf | Experimental | Yes | Yes | – | – |  |
| Calendar file | ics | Experimental | Yes | Yes | – | – |  |

## Other

| Format | Extensions | Status | Opens | Edits | Converts to | Compressed | What to know |
|---|---|---|---|---|---|---|---|
| STL model | stl | Partial | Yes | No | – | – |  |
| OBJ model | obj | Partial | Yes | No | – | – | Shape only, without materials. |
| DXF drawing | dxf | Partial | Partly | No | – | – | Lines, polylines, circles and arcs of text DXF files. |
| glTF model | gltf, glb | Unsupported | No | No | – | – | Details only. |
| AutoCAD drawing | dwg | Unsupported | No | No | – | – | Details only. Reading DWG needs a paid library. |
| STEP model | step, stp, iges, igs, ifc, 3ds, fbx, dgn, dwf, blend | Unsupported | No | No | – | – | Details only. |
| Visio drawing | vsdx, vsd | Unsupported | No | No | – | – | Details only. |
| Email message | eml | Partial | Yes | No | – | – |  |
| Outlook message | msg | Experimental | Partly | No | – | – | Sender, subject and text. |
| Outlook mailbox | pst | Unsupported | No | No | – | – | Details only. |
| Medical image | dcm, dicom | Experimental | Partly | No | – | – | Header details only. Not for diagnosis. |
| Android app | apk | Experimental | Partly | No | – | – | Details and permissions. Never installed or run. |
| Windows program | exe, dll, msi | Unsupported | No | No | – | – | Details only. Never run. |
| Unknown data | bin, dat, pdb | Experimental | Partly | No | – | – | Shows the first bytes. |
