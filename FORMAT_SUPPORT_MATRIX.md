# Format support

Generated from the format registry in `engine/.../Format.kt`, which is also what the app shows on screen.

"Converts to" lists only the routes that were run on an Android 14 emulator with a real file and whose result was reopened and checked. A dash means no test file of that type was available, so the conversion is offered in the app but unproven, or that there is none.


## PDF

| Format | Extensions | Opens | Edits | Converts to (tested) | What to know |
|---|---|---|---|---|---|
| PDF document | pdf | Yes | Yes | DOCX, HTML, JPG, MD, ODT, PNG, PPTX, TXT, WEBP, XLSX |  |

## Documents

| Format | Extensions | Opens | Edits | Converts to (tested) | What to know |
|---|---|---|---|---|---|
| Word document | docx | Yes | Yes | HTML, JPG, MD, ODT, PDF, PNG, PPTX, TXT, WEBP, XLSX | Text boxes and charts are kept in the file but not shown. |
| Word document with macros | docm | Yes | Yes | – | Macros are kept and never run. |
| Word template | dotx | Yes | Yes | – |  |
| Word 97-2003 document | doc, dot | Partly | No | DOCX, HTML, JPG, MD, ODT, PDF, PNG, PPTX, TXT, WEBP, XLSX | Text only. Convert to DOCX to edit. |
| OpenDocument text | odt | Partly | No | DOCX, HTML, JPG, MD, PDF, PNG, PPTX, TXT, WEBP, XLSX | Text, headings and lists. Convert to DOCX to edit. |
| Rich text | rtf | Partly | No | DOCX, HTML, JPG, MD, ODT, PDF, PNG, PPTX, TXT, WEBP, XLSX | Text only. Convert to DOCX to edit. |
| EPUB book | epub | Yes | No | DOCX, HTML, JPG, MD, ODT, PDF, PNG, PPTX, TXT, WEBP, XLSX |  |
| Mobipocket book | mobi, prc | Partly | No | – | Text of books without copy protection. |
| Kindle book | azw, azw3 | No | No | – | Details only. Kindle books are usually copy protected. |
| XPS document | xps, oxps | Partly | No | – | Text only. |

## Spreadsheets

| Format | Extensions | Opens | Edits | Converts to (tested) | What to know |
|---|---|---|---|---|---|
| Excel workbook | xlsx | Yes | Yes | CSV, DOCX, HTML, JPG, JSON, JSONL, MD, ODS, ODT, PDF, PNG, PPTX, TSV, TXT, WEBP, XML, YAML | Charts are kept in the file but not shown. |
| Excel workbook with macros | xlsm | Yes | Yes | – | Macros are kept and never run. |
| Excel 97-2003 workbook | xls | Yes | Yes | CSV, DOCX, HTML, JPG, JSON, JSONL, MD, ODS, ODT, PDF, PNG, PPTX, TSV, TXT, WEBP, XLSX, XML, YAML |  |
| Excel binary workbook | xlsb | No | No | – | Details only. |
| OpenDocument spreadsheet | ods, ots | Partly | No | CSV, DOCX, HTML, JPG, JSON, JSONL, MD, ODT, PDF, PNG, PPTX, TSV, TXT, WEBP, XLSX, XML, YAML | Values only. Convert to XLSX to edit. |
| Comma-separated values | csv | Yes | Yes | DOCX, HTML, JPG, JSON, JSONL, MD, ODS, PDF, PNG, PPTX, TSV, TXT, WEBP, XLSX, XML, YAML |  |
| Tab-separated values | tsv, tab | Yes | Yes | – |  |
| Data interchange | dif | Partly | No | – | Shown as text. |
| Apple Numbers | numbers | Partly | No | – | Shows the preview image saved in the file. |

## Presentations

| Format | Extensions | Opens | Edits | Converts to (tested) | What to know |
|---|---|---|---|---|---|
| PowerPoint presentation | pptx, ppsx | Yes | Yes | DOCX, HTML, JPG, MD, ODT, PDF, PNG, TXT, WEBP, XLSX | Charts, SmartArt and animations are kept in the file but not shown. |
| PowerPoint with macros | pptm | Yes | Yes | – | Macros are kept and never run. |
| PowerPoint 97-2003 | ppt, pps | Partly | No | DOCX, HTML, MD, ODT, PDF, TXT | Slide text only. |
| OpenDocument presentation | odp | Partly | No | DOCX, HTML, MD, ODT, PDF, TXT | Slide text only. |
| Apple Keynote | key | Partly | No | – | Shows the preview image saved in the file. |

## Documents

| Format | Extensions | Opens | Edits | Converts to (tested) | What to know |
|---|---|---|---|---|---|
| Apple Pages | pages | Partly | No | – | Shows the preview image saved in the file. |

## Pictures

| Format | Extensions | Opens | Edits | Converts to (tested) | What to know |
|---|---|---|---|---|---|
| JPEG image | jpg, jpeg, jfif | Yes | Yes | BMP, GIF, ICO, JP2, PDF, PNG, TIFF, WEBP |  |
| PNG image | png | Yes | Yes | BMP, GIF, ICO, JP2, JPG, PDF, TIFF, WEBP |  |
| WebP image | webp | Yes | Yes | BMP, GIF, ICO, JP2, JPG, PDF, PNG, TIFF |  |
| HEIF photo | heic, heif | Yes | Yes | – | Edits export to JPG, PNG or WebP. |
| AVIF image | avif | Yes | Yes | – | Needs Android 12 or later. Edits export to JPG, PNG or WebP. |
| GIF image | gif | Yes | Partly | BMP, ICO, JP2, JPG, MP4, PDF, PNG, TIFF, WEBP | Editing works on the first frame. |
| Bitmap image | bmp, dib | Yes | Yes | GIF, ICO, JP2, JPG, PDF, PNG, TIFF, WEBP |  |
| TIFF image | tif, tiff | Yes | Yes | BMP, GIF, ICO, JP2, JPG, PDF, PNG, WEBP | Opens the first page. |
| Icon | ico | Yes | Yes | – |  |
| SVG drawing | svg | Yes | Partly | BMP, GIF, ICO, JP2, JPG, PDF, PNG, TIFF, WEBP | Edits as code, or as a picture once converted. |
| Camera raw | cr2, nef, arw, raf | Partly | No | – | Shows the preview the camera saved in the file. |
| DNG raw photo | dng | Yes | Partly | – | Edits export to JPG, PNG or WebP. |
| Photoshop document | psd, psb | Partly | Partly | – | Opens the merged picture. Layers are not shown or saved. |
| JPEG 2000 image | jp2, j2k, jpf | Yes | Partly | – | Edits export to JPG, PNG or WebP. |
| Illustrator file | ai | Partly | No | – | Opens the PDF copy that Illustrator saves inside. |
| Encapsulated PostScript | eps, ps | No | No | – | Details only. No PostScript engine is included. |

## Video

| Format | Extensions | Opens | Edits | Converts to (tested) | What to know |
|---|---|---|---|---|---|
| MP4 video | mp4, m4v | Yes | Yes | AAC, AIFF, AVI, FLAC, GIF, M4A, MKV, MOV, MP3, MPG, OGG, OPUS, WAV, WEBM, WMA, WMV |  |
| QuickTime video | mov, qt | Yes | Yes | – |  |
| Matroska video | mkv | Yes | Yes | AAC, AIFF, FLAC, GIF, M4A, MP3, MP4, OGG, OPUS, WAV, WMA |  |
| WebM video | webm | Yes | Yes | AAC, AIFF, AVI, FLAC, GIF, M4A, MKV, MOV, MP3, MP4, MPG, OGG, OPUS, WAV, WMA, WMV |  |
| AVI video | avi | Partly | Yes | AAC, AIFF, FLAC, GIF, M4A, MP3, MP4, OGG, OPUS, WAV, WMA | Plays after a quick conversion. |
| Windows Media video | wmv, asf | Partly | Yes | AAC, AIFF, FLAC, GIF, M4A, MP3, MP4, OGG, OPUS, WAV, WMA | Plays after a quick conversion. |
| Flash video | flv | Yes | Yes | AAC, AIFF, FLAC, GIF, M4A, MP3, MP4, OGG, OPUS, WAV, WMA |  |
| 3GP video | 3gp, 3g2 | Yes | Yes | – |  |
| MPEG video | mpg, mpeg, vob | Partly | Yes | – | Plays after a quick conversion. |
| MPEG transport stream | mts, m2ts, ts | Yes | Yes | – |  |
| MXF video | mxf | Partly | Yes | – | Plays after a quick conversion. |
| Ogg video | ogv | Partly | Yes | – | Plays after a quick conversion. |

## Audio

| Format | Extensions | Opens | Edits | Converts to (tested) | What to know |
|---|---|---|---|---|---|
| MP3 audio | mp3 | Yes | Yes | AAC, AIFF, FLAC, M4A, OGG, OPUS, WAV, WMA |  |
| WAV audio | wav | Yes | Yes | AAC, AIFF, FLAC, M4A, MP3, OGG, OPUS, WMA |  |
| FLAC audio | flac | Yes | Yes | AAC, AIFF, M4A, MP3, OGG, OPUS, WAV, WMA |  |
| AAC audio | aac | Yes | Yes | – |  |
| MPEG-4 audio | m4a, m4b, alac | Yes | Yes | AAC, AIFF, FLAC, MP3, OGG, OPUS, WAV, WMA |  |
| Ogg Vorbis audio | ogg, oga | Yes | Yes | AAC, AIFF, FLAC, M4A, MP3, OPUS, WAV, WMA |  |
| Opus audio | opus | Yes | Yes | AAC, AIFF, FLAC, M4A, MP3, OGG, WAV, WMA |  |
| Windows Media audio | wma | Partly | Yes | AAC, AIFF, FLAC, M4A, MP3, OGG, OPUS, WAV | Plays after a quick conversion. |
| AIFF audio | aif, aiff | Partly | Yes | – | Plays after a quick conversion. |
| AMR audio | amr | Yes | Yes | – |  |
| MIDI music | mid, midi | Yes | No | – | Plays with the phone's own instruments. |

## Archives

| Format | Extensions | Opens | Edits | Converts to (tested) | What to know |
|---|---|---|---|---|---|
| ZIP archive | zip | Yes | Partly | 7Z, TAR, TGZ | Create, open and extract. Files inside open as copies. |
| RAR archive | rar | Partly | No | – | RAR4 opens. RAR5 does not. RAR can't be created. |
| 7-Zip archive | 7z | Yes | Partly | – | Create, open and extract. |
| TAR archive | tar | Yes | Partly | 7Z, TGZ, ZIP | Create, open and extract. |
| Compressed TAR | tgz, tar.gz, tbz2, tar.bz2 | Yes | Partly | – | Create, open and extract. |
| GZIP file | gz | Yes | No | – |  |
| BZIP2 file | bz2 | Yes | No | – |  |
| XZ file | xz | Yes | No | – |  |
| Zstandard file | zst | Yes | No | – |  |
| Disc image | iso | Yes | No | – | ISO 9660 and Joliet discs. |
| Cabinet archive | cab | No | No | – | Details only. |

## Text, code and data

| Format | Extensions | Opens | Edits | Converts to (tested) | What to know |
|---|---|---|---|---|---|
| Plain text | txt, text, log, ini | Yes | Yes | DOCX, HTML, JPG, MD, ODT, PDF, PNG, PPTX, WEBP, XLSX |  |
| Markdown | md, markdown | Yes | Yes | DOCX, HTML, ODT, PDF, TXT |  |
| Web page | html, htm, xhtml | Yes | Yes | DOCX, JPG, MD, ODT, PDF, PNG, PPTX, TXT, WEBP, XLSX | Scripts are never run. |
| LaTeX source | tex | Yes | Yes | – |  |
| JSON data | json | Yes | Yes | TXT, XML, YAML |  |
| JSON lines | jsonl, ndjson | Yes | Yes | – |  |
| YAML data | yaml, yml | Yes | Yes | JSON, TXT, XML |  |
| XML data | xml | Yes | Yes | JSON, TXT, YAML |  |
| TOML config | toml | Yes | Yes | – |  |
| SQL script | sql | Yes | Yes | – | Scripts are never run. |
| JavaScript | js, mjs, jsx | Yes | Yes | – |  |
| TypeScript | tsx, mts, cts | Yes | Yes | – |  |
| Python | py | Yes | Yes | DOCX, HTML, MD, ODT, PDF, TXT |  |
| Java | java | Yes | Yes | – |  |
| Kotlin | kt, kts | Yes | Yes | DOCX, HTML, MD, ODT, PDF, TXT |  |
| C and C++ | c, cpp, cc, h | Yes | Yes | – |  |
| Style sheet | css, scss, less | Yes | Yes | – |  |
| PHP | php | Yes | Yes | – |  |
| Go | go | Yes | Yes | – |  |
| Rust | rs | Yes | Yes | – |  |
| Shell script | sh, bash, bat, cmd | Yes | Yes | – | Scripts are never run. |
| SQLite database | db, sqlite, sqlite3 | Yes | No | – | Browse tables. Read only. |

## Other

| Format | Extensions | Opens | Edits | Converts to (tested) | What to know |
|---|---|---|---|---|---|
| STL model | stl | Yes | No | – |  |
| OBJ model | obj | Yes | No | – | Shape only, without materials. |
| DXF drawing | dxf | Partly | No | – | Lines, polylines, circles and arcs of text DXF files. |
| glTF model | gltf, glb | No | No | – | Details only. |
| AutoCAD drawing | dwg | No | No | – | Details only. Reading DWG needs a paid library. |
| STEP model | step, stp, iges, igs | No | No | – | Details only. |
| Visio drawing | vsdx, vsd | No | No | – | Details only. |
| Email message | eml | Yes | No | – |  |
| Outlook message | msg | Partly | No | – | Sender, subject and text. |
| Outlook mailbox | pst | No | No | – | Details only. |

## Text, code and data

| Format | Extensions | Opens | Edits | Converts to (tested) | What to know |
|---|---|---|---|---|---|
| Contact card | vcf | Yes | Yes | – |  |
| Calendar file | ics | Yes | Yes | – |  |

## Other

| Format | Extensions | Opens | Edits | Converts to (tested) | What to know |
|---|---|---|---|---|---|
| Medical image | dcm, dicom | Partly | No | – | Header details only. Not for diagnosis. |
| Android app | apk | Partly | No | – | Details and permissions. Never installed or run. |

## Archives

| Format | Extensions | Opens | Edits | Converts to (tested) | What to know |
|---|---|---|---|---|---|
| Java archive | jar | Yes | No | – | Browse only. Never run. |

## Other

| Format | Extensions | Opens | Edits | Converts to (tested) | What to know |
|---|---|---|---|---|---|
| Windows program | exe, dll, msi | No | No | – | Details only. Never run. |
| Unknown data | bin, dat, pdb | Partly | No | – | Shows the first bytes. |
