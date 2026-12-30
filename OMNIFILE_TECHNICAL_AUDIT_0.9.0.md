# OmniFile 0.9.0: technical audit

| | |
|---|---|
| Date | 30 December 2026 |
| Code audited | commit `3743f54`, `versionName 0.9.0`, `versionCode 9`, the exact commit behind the published release |
| Method | Source reading, dependency files, the published APK opened and inspected, test results from GitHub Actions, output files re-checked with other programs |
| Changes made | None to the project. This report is the only new file |

**Verdict: a broad, working test build. It is not ready for a public or paid release.** Most main features run on an emulator. No physical phone has run it, 67 of its 115 formats have never been tried with a real file, and this audit found faults that can lose data or expose passwords.

## How to read this report

| Label | Meaning |
|---|---|
| **V** (verified) | Ran on an Android emulator with a real file, and the result was checked |
| **O** (opened) | A real sample opened on the emulator without an error, but editing it was not checked |
| **C** (code only) | The code exists. It has never been tried with a real sample |
| **UNKNOWN** | Not measured, or could not be determined |

"Verified" never means "tested on a phone". All device tests ran on an Android 14 (API 34) x86_64 emulator with software graphics.

### Corrections to what I told you before

1. **I named the wrong failing test.** `DEVELOPMENT_STATUS.md` and my release message say the image editor flow stopped. That was the previous commit. On the released commit the image editor passed, and the PDF pages, form and edit-text flow failed.
2. **My feature list was too generous.** It mixed tested features with ones that only exist in code, such as HEIC, PSD, RAR, camera raw and password-protected workbooks. This report separates them.
3. **The self-ratings in `DEVELOPMENT_STATUS.md` (8.0 to 9.3) are my own opinion.** They were not based on phone testing and were given before the faults below were found. Don't rely on them.

### The most serious findings

| # | Finding | How sure |
|---|---|---|
| 1 | Passwords typed for PDF and ZIP jobs are saved as plain text in the app's database until Activity is cleared | Confirmed in code |
| 2 | Redaction can leave the value of a form field, plus bookmarks, metadata and attachments, inside the PDF | Code reading, not reproduced |
| 3 | Rotating, reordering, extracting or splitting PDF pages silently drops bookmarks and form fields | Code reading, not reproduced |
| 4 | Editing a password-protected PDF or workbook saves a copy with no password, and nothing tells the user | Code reading, not reproduced |
| 5 | Spreadsheets can be saved with out-of-date totals for cells that were not on screen | Partly confirmed in an output file |
| 6 | Text such as `12D` or `5f` in a CSV becomes the number 12 or 5 | Code reading, number rule confirmed on a Java runtime |
| 7 | The signing key and its password are public in the repository | Confirmed |

---

## 1. Project architecture

**1.1 Languages and frameworks.** Kotlin 2.0.21 with Jetpack Compose (BOM 2024.12.01, Compose 1.7.6, Material 3 1.3.1). AGSL is used for the glass shader and OpenGL ES for 3D models. There is one small Java file, a stand-in for `java.awt.Color` that Apache POI needs. Built with Gradle 8.11.1, Android Gradle Plugin 8.7.3, KSP 2.0.21-1.0.28 and Java 17.

**1.2 Native Kotlin and Compose?** Yes. There is no Flutter, React Native or web wrapper. A `WebView` is used only for EPUB pages and HTML/Markdown preview. The `web/` folder is the design prototype and is not in the APK.

**1.3 Architecture.** Layered, with some MVVM. It is **not Clean Architecture**.
- One activity, one shared `AppVm` view model (`app/.../Main.kt`), Hilt for injection, and stores for files, settings and jobs.
- The engine is a separate module with no user interface code.
- There are no use-case classes and no view model per screen. Editors hold their state inside composables, so unsaved edits are lost if Android ends the app.

**1.4 Modules.** Three: `:engine` (file processing), `:app` (screens), `:uitest` (tests that drive the release APK).

**1.5 Size.** 42 main source files: 20 in `engine`, 22 in `app`. About 5,800 lines, but 788 KB of source, because many lines hold several statements (the longest is 1,567 characters). The line count makes the project look smaller than it is, and the style makes it hard to review and maintain. Tests: 3 files, about 260 lines.

**1.6 Major dependencies.** See section 11.

**1.7 Native Android versus external libraries.**

| Area | Android itself | External library |
|---|---|---|
| PDF | Viewing (`PdfRenderer`, which is PDFium); creating (`PdfDocument`) | Editing: PdfBox-Android |
| Word, PowerPoint | Text layout and drawing | None. OmniFile's own engine reads and writes the files |
| Excel | Grid drawing | Apache POI |
| Images | `ImageDecoder`, `Canvas`, `Bitmap` | FFmpeg, AndroidSVG, ExifInterface, ML Kit for cut-out |
| Video, audio | MediaCodec, through other libraries | FFmpegKit, Media3 |
| Text recognition | None | ML Kit, bundled in the APK |
| Archives | None | Commons Compress, Zip4j, Junrar, XZ, zstd-jni |
| Haptics, 3D, SQLite, print, share | Yes | None |

**1.8 Commercial SDKs or paid APIs.** None.

**1.9 Commercial licensing restrictions.** Yes, manageable but not finished. See section 12.

**1.10 Easy to add formats?** Mostly.
- *Converters:* yes. A new format is a row in `Format.kt` plus an adapter that declares its routes in `Adapters.kt`. Multi-step routes then appear by themselves.
- *Editors:* only partly. `OpenScreen` in `ui/Open.kt` chooses the screen with a fixed `when` list, and there is no shared editor interface. A new editor would not require rewriting others, but it needs edits in several places.

---

## 2. File format compatibility

**2.1 Supported extensions.** The registry (`engine/.../Format.kt`) lists **115 formats and 201 different extensions**. All are in the table below.

**2.2 to 2.6 Counts.** "Claimed" is what the code declares. "Tried" is what a real sample has proved.

| Question | Claimed in code | Tried with a real sample |
|---|---|---|
| Opened | 105 (77 fully, 28 partly) | **48** (38 fully, 10 partly) |
| Previewed | Same 105. The other 10 show file details only | 48 |
| Edited | 73 (64 fully, 9 partly) | **8** edited, saved and reopened: PDF, DOCX, XLSX, XLS, PPTX, JPG, MP4, MP3 |
| Converted from | 87 | **43** |
| Converted to | 43 | **43** |
| Compressed, with a method made for that type | 59 | **3**: PDF, JPG, MKV. All other files are only wrapped in GZIP |

Some editors share code, so other formats will probably behave like a tested relative (DOCM like DOCX, for example). That is an expectation, not a result.

**2.7 Work offline.** All of them. No format needs a server.

**2.8 Need internet.** No format does. Two *features* do, once each: background removal and the camera document scanner. Both come from Google Play services, which may download them first.

**2.9 HEIC/HEIF.** Implemented through Android's own `ImageDecoder`. **Unverified:** no HEIC file was ever tested. It opens HEIC and exports JPG, PNG or WebP. It cannot write HEIC.

**2.10 Are these formats genuine?**

| Format | What the code does | Real file tested? |
|---|---|---|
| PSD | Shows the merged picture through FFmpeg. No layers | No |
| DWG | **Not supported.** File details only | No |
| Camera RAW | Shows the JPEG preview stored by the camera. The raw sensor data is not processed. DNG may decode through Android | No |
| DICOM | Header details only. **No medical image is shown** | No |
| EPUB | Reads chapters and contents | Yes |
| RAR | RAR4 extraction only. RAR5, now the common type, is refused | No |
| 3D | STL and OBJ in a simple viewer without materials. GLTF, STEP, IGES, IFC, 3DS and FBX show details only | STL and OBJ yes, with a very small model |

**2.11 Detection.** Yes, by content first (`Detector.kt`): file signatures in the first 64 KB, then the contents of ZIP and old Office containers, then text patterns, and the extension last. A misnamed file opens correctly and shows a notice. MIME type is **not** used to identify content. It only helps to name shared files that arrive without an extension.

**2.12 Unsupported or damaged files.** An unknown type opens a screen with details and its first bytes. A damaged file shows a plain message and a way back. Damaged PDFs can be sent to Repair. Tested with a cut-off workbook, a damaged PDF and invalid JSON.

### Format compatibility table

"Tested / offered" counts conversions checked on the emulator against conversions the app offers. "Partly" means text only, a preview only, or another limit.

| Format | Extensions | Opens | Edits | Converts to (tested / offered) | Compresses | Main engine | Evidence |
|---|---|---|---|---|---|---|---|
| PDF document | pdf | Yes | Yes | 10 / 10 | Yes, tested | PDFium (view), PdfBox (edit) | **V** |
| Word document | docx | Yes | Yes | 10 / 10 | Pictures only, untested | Own OOXML engine | **V** |
| Word document with macros | docm | Yes | Yes | 0 / 11 | Pictures only, untested | Own OOXML engine | C |
| Word template | dotx | Yes | Yes | 0 / 11 | Pictures only, untested | Own OOXML engine | C |
| Word 97-2003 document | doc dot | Partly | No | 11 / 11 | GZIP only | POI HWPF text | O |
| OpenDocument text | odt | Partly | No | 10 / 10 | GZIP only | Own XML reader | O |
| Rich text | rtf | Partly | No | 11 / 11 | GZIP only | Own reader | O |
| EPUB book | epub | Yes | No | 11 / 11 | GZIP only | Own reader, WebView | O |
| Mobipocket book | mobi prc | Partly | No | 0 / 6 | GZIP only | Own reader | C |
| Kindle book | azw azw3 | Details only | No | None | GZIP only | None | C |
| XPS document | xps oxps | Partly | No | 0 / 6 | GZIP only | Own reader | C |
| Excel workbook | xlsx | Yes | Yes | 17 / 17 | Pictures only, untested | Apache POI | **V** |
| Excel workbook with macros | xlsm | Yes | Yes | 0 / 18 | Pictures only, untested | Apache POI | C |
| Excel 97-2003 workbook | xls | Yes | Yes | 18 / 18 | GZIP only | Apache POI | **V** |
| Excel binary workbook | xlsb | Details only | No | None | GZIP only | None | C |
| OpenDocument spreadsheet | ods ots | Partly | No | 17 / 17 | GZIP only | Own reader, POI grid | O |
| Comma-separated values | csv | Yes | Yes | 16 / 16 | GZIP only | Own parser, POI grid | O |
| Tab-separated values | tsv tab | Yes | Yes | 0 / 16 | GZIP only | Own parser, POI grid | C |
| Data interchange | dif | Partly | No | None | GZIP only | Text editor | C |
| Apple Numbers | numbers | Partly | No | None | GZIP only | Embedded preview picture | C |
| PowerPoint presentation | pptx ppsx | Yes | Yes | 10 / 10 | Pictures only, untested | Own OOXML engine | **V** |
| PowerPoint with macros | pptm | Yes | Yes | 0 / 11 | Pictures only, untested | Own OOXML engine | C |
| PowerPoint 97-2003 | ppt pps | Partly | No | 6 / 6 | GZIP only | POI HSLF text | O |
| OpenDocument presentation | odp | Partly | No | 6 / 6 | GZIP only | Own XML reader | O |
| Apple Keynote | key | Partly | No | None | GZIP only | Embedded preview picture | C |
| Apple Pages | pages | Partly | No | None | GZIP only | Embedded preview picture | C |
| JPEG image | jpg jpeg jfif | Yes | Yes | 8 / 8 | Yes, tested | ImageDecoder, Canvas | **V** |
| PNG image | png | Yes | Yes | 8 / 8 | Yes, untested | ImageDecoder, Canvas | O |
| WebP image | webp | Yes | Yes | 8 / 8 | Yes, untested | ImageDecoder, Canvas | O |
| HEIF photo | heic heif | Yes | Yes | 0 / 9 | Yes, untested | ImageDecoder, Canvas | C |
| AVIF image | avif | Yes | Yes | 0 / 9 | Yes, untested | ImageDecoder, Canvas | C |
| GIF image | gif | Yes | Partly | 9 / 9 | Yes, untested | ImageDecoder, Canvas | O |
| Bitmap image | bmp dib | Yes | Yes | 8 / 8 | Yes, untested | ImageDecoder, Canvas | O |
| TIFF image | tif tiff | Yes | Yes | 8 / 8 | Yes, untested | FFmpeg | O |
| Icon | ico | Yes | Yes | 0 / 8 | Yes, untested | FFmpeg | C |
| SVG drawing | svg | Yes | Partly | 9 / 9 | Yes, but turns into a JPG | AndroidSVG | O |
| Camera raw | cr2 nef arw raf orf rw2 | Partly | No | 0 / 9 | Yes, untested | Embedded JPEG preview | C |
| DNG raw photo | dng | Yes | Partly | 0 / 9 | Yes, untested | ImageDecoder or embedded preview | C |
| Photoshop document | psd psb | Partly | Partly | 0 / 9 | Yes, untested | FFmpeg, merged picture | C |
| JPEG 2000 image | jp2 j2k jpf | Yes | Partly | 0 / 8 | Yes, untested | FFmpeg | C |
| Illustrator file | ai | Partly | No | 0 / 11 | Yes, untested | PDFium (PDF inside) | C |
| Encapsulated PostScript | eps ps | Details only | No | None | GZIP only | None | C |
| MP4 video | mp4 m4v | Yes | Yes | 16 / 16 | Yes, untested | ExoPlayer, FFmpeg | **V** |
| QuickTime video | mov qt | Yes | Yes | 0 / 16 | Yes, untested | ExoPlayer, FFmpeg | C |
| Matroska video | mkv | Yes | Yes | 11 / 16 | Yes, tested | ExoPlayer, FFmpeg | O |
| WebM video | webm | Yes | Yes | 16 / 16 | Yes, untested | ExoPlayer, FFmpeg | O |
| AVI video | avi | Partly | Yes | 11 / 16 | Yes, untested | ExoPlayer, FFmpeg | O |
| Windows Media video | wmv asf | Partly | Yes | 11 / 16 | Yes, untested | ExoPlayer, FFmpeg | O |
| Flash video | flv | Yes | Yes | 11 / 17 | Yes, untested | ExoPlayer, FFmpeg | O |
| 3GP video | 3gp 3g2 | Yes | Yes | 0 / 17 | Yes, untested | ExoPlayer, FFmpeg | C |
| MPEG video | mpg mpeg vob | Partly | Yes | 0 / 16 | Yes, untested | ExoPlayer, FFmpeg | C |
| MPEG transport stream | mts m2ts ts | Yes | Yes | 0 / 17 | Yes, untested | ExoPlayer, FFmpeg | C |
| MXF video | mxf | Partly | Yes | 0 / 17 | Yes, untested | ExoPlayer, FFmpeg | C |
| Ogg video | ogv | Partly | Yes | 0 / 17 | Yes, untested | ExoPlayer, FFmpeg | C |
| MP3 audio | mp3 | Yes | Yes | 8 / 8 | Yes, untested | ExoPlayer, FFmpeg | **V** |
| WAV audio | wav | Yes | Yes | 8 / 8 | Yes, untested | ExoPlayer, FFmpeg | O |
| FLAC audio | flac | Yes | Yes | 8 / 8 | Yes, untested | ExoPlayer, FFmpeg | O |
| AAC audio | aac | Yes | Yes | 0 / 8 | Yes, untested | ExoPlayer, FFmpeg | C |
| MPEG-4 audio | m4a m4b alac | Yes | Yes | 8 / 8 | Yes, untested | ExoPlayer, FFmpeg | O |
| Ogg Vorbis audio | ogg oga | Yes | Yes | 8 / 8 | Yes, untested | ExoPlayer, FFmpeg | O |
| Opus audio | opus | Yes | Yes | 8 / 8 | Yes, untested | ExoPlayer, FFmpeg | O |
| Windows Media audio | wma | Partly | Yes | 8 / 8 | Yes, untested | ExoPlayer, FFmpeg | O |
| AIFF audio | aif aiff | Partly | Yes | 0 / 8 | Yes, untested | ExoPlayer, FFmpeg | C |
| AMR audio | amr | Yes | Yes | 0 / 9 | Yes, untested | ExoPlayer, FFmpeg | C |
| MIDI music | mid midi | Yes | No | None | No | ExoPlayer, FFmpeg | C |
| ZIP archive | zip | Yes | Partly | 3 / 3 | Repack as 7Z, untested | Commons Compress, Zip4j | O |
| RAR archive | rar | Partly | No | 0 / 4 | Repack as 7Z, untested | Junrar 7.5.5 | C |
| 7-Zip archive | 7z | Yes | Partly | 0 / 3 | Repack as 7Z, untested | Commons Compress | C |
| TAR archive | tar | Yes | Partly | 3 / 3 | Repack as 7Z, untested | Commons Compress | C |
| Compressed TAR | tgz tar.gz tbz2 tar.bz2 txz tar.xz tzst tar.zst | Yes | Partly | 0 / 3 | Repack as 7Z, untested | Commons Compress | O |
| GZIP file | gz | Yes | No | None | Repack as 7Z, untested | Commons Compress | C |
| BZIP2 file | bz2 | Yes | No | None | Repack as 7Z, untested | Commons Compress | C |
| XZ file | xz | Yes | No | None | Repack as 7Z, untested | Commons Compress | C |
| Zstandard file | zst | Yes | No | None | Repack as 7Z, untested | zstd-jni | C |
| Disc image | iso | Yes | No | 0 / 4 | Repack as 7Z, untested | Own ISO 9660 reader | C |
| Cabinet archive | cab | Details only | No | None | GZIP only | None | C |
| Plain text | txt text log ini env conf properties gitignore | Yes | Yes | 10 / 10 | GZIP only | Own text editor | O |
| Markdown | md markdown | Yes | Yes | 5 / 5 | GZIP only | Text editor, WebView | O |
| Web page | html htm xhtml | Yes | Yes | 10 / 10 | GZIP only | Text editor, WebView | O |
| LaTeX source | tex | Yes | Yes | 0 / 6 | GZIP only | Own text editor | C |
| JSON data | json | Yes | Yes | 5 / 5 | Minify | Own text editor | O |
| JSON lines | jsonl ndjson | Yes | Yes | 0 / 10 | GZIP only | Own text editor | C |
| YAML data | yaml yml | Yes | Yes | 3 / 5 | GZIP only | Own text editor | O |
| XML data | xml | Yes | Yes | 3 / 5 | Minify | Own text editor | O |
| TOML config | toml | Yes | Yes | 0 / 6 | GZIP only | Own text editor | C |
| SQL script | sql | Yes | Yes | 0 / 6 | GZIP only | Own text editor | C |
| JavaScript | js mjs jsx | Yes | Yes | 0 / 6 | GZIP only | Own text editor | C |
| TypeScript | tsx mts cts | Yes | Yes | 0 / 6 | GZIP only | Own text editor | C |
| Python | py | Yes | Yes | 6 / 6 | GZIP only | Own text editor | O |
| Java | java | Yes | Yes | 0 / 6 | GZIP only | Own text editor | C |
| Kotlin | kt kts | Yes | Yes | 6 / 6 | GZIP only | Own text editor | O |
| C and C++ | c cpp cc h hpp | Yes | Yes | 0 / 6 | GZIP only | Own text editor | C |
| Style sheet | css scss less | Yes | Yes | 0 / 6 | Minify | Own text editor | C |
| PHP | php | Yes | Yes | 0 / 6 | GZIP only | Own text editor | C |
| Go | go | Yes | Yes | 0 / 6 | GZIP only | Own text editor | C |
| Rust | rs | Yes | Yes | 0 / 6 | GZIP only | Own text editor | C |
| Shell script | sh bash bat cmd ps1 | Yes | Yes | 0 / 6 | GZIP only | Own text editor | C |
| SQLite database | db sqlite sqlite3 | Yes | No | None | GZIP only | Android SQLite, read-only | O |
| STL model | stl | Yes | No | None | GZIP only | Own OpenGL ES viewer | O |
| OBJ model | obj | Yes | No | None | GZIP only | Own OpenGL ES viewer | O |
| DXF drawing | dxf | Partly | No | None | GZIP only | Own 2D line reader | O |
| glTF model | gltf glb | Details only | No | None | GZIP only | None | C |
| AutoCAD drawing | dwg | Details only | No | None | GZIP only | None | C |
| STEP model | step stp iges igs ifc 3ds fbx dgn dwf blend | Details only | No | None | GZIP only | None | C |
| Visio drawing | vsdx vsd | Details only | No | None | GZIP only | None | C |
| Email message | eml | Yes | No | None | GZIP only | Own MIME reader | O |
| Outlook message | msg | Partly | No | None | GZIP only | POI HSMF | C |
| Outlook mailbox | pst | Details only | No | None | GZIP only | None | C |
| Contact card | vcf | Yes | Yes | 0 / 6 | GZIP only | Own text editor | C |
| Calendar file | ics | Yes | Yes | 0 / 6 | GZIP only | Own text editor | C |
| Medical image | dcm dicom | Partly | No | None | GZIP only | Own reader | C |
| Android app | apk | Partly | No | None | GZIP only | Android PackageManager | C |
| Java archive | jar | Yes | No | 0 / 4 | Repack as 7Z, untested | Commons Compress | C |
| Windows program | exe dll msi | Details only | No | None | GZIP only | None | C |
| Unknown data | bin dat pdb | Partly | No | None | GZIP only | Own reader | C |

**FLV note:** its conversion to other formats is verified. In the app itself, the screenshot taken after 6 seconds still shows "Preparing this FLV for playback", so playback is unconfirmed.

---

## 3. Document and PDF engine

**3.1 Libraries.** Viewing: Android `PdfRenderer` (PDFium). Editing: PdfBox-Android 2.0.27.0. Creating PDFs from Office files: Android `PdfDocument`. Code: `engine/.../PdfOps.kt`.

**3.2 Editing existing text.** Partly. The old letters are truly removed from the page and new text is drawn at the same place, size, colour and weight. **The original font is not reused.** A similar Android font replaces it. It works one line at a time and does not reflow paragraphs. It cannot edit text inside pictures or nested form objects. Engine test: passed. On-screen test: **failed on the released build** because the test could not find the button.

**3.3 Embedded fonts.** Shown correctly when viewing, and kept in pages you don't edit. New text uses Android's fonts, which are embedded in the result.

**3.4 Offline text recognition.** Yes. ML Kit text recognition 16.0.1, with its models inside the APK.

**3.5 Languages.** Two recognisers: Latin (English and other languages in Latin letters) and Devanagari (Hindi, Marathi, Nepali, Sanskrit). Only English and Hindi were tested. There is no Tamil, Bengali, Arabic, Chinese, Japanese or Korean, and no handwriting support.

**3.6 Hindi.** Implemented and tested, but lightly. The test reads one clean computer-drawn phrase, "नमस्ते भारत". Accuracy on photographed or scanned Hindi is **UNKNOWN**.

**3.7 Redaction.** **Not complete.** On a redacted page the text and images are genuinely removed: the page is replaced by a 200 dpi picture with black boxes, and a test confirms the words are gone. But `burn()` does not clean what is stored outside the page: form field values, bookmark titles, document metadata and attachments. A name typed in a form field could survive. **Don't use it for confidential documents until this is fixed.** The redacted page also loses its selectable text.

**3.8 Digital signatures.** Only a visual, handwritten signature picture. No certificate signing or checking. Editing a digitally signed PDF will invalidate its signature, and the app gives no warning.

**3.9 Password-protected PDFs.** They can be opened and edited with the password. Two problems:
- The edited copy is saved **without a password**, and the user is not told.
- A decrypted copy stays in the app's private cache until the cache is cleared.

Opening through the password screen was not tested in the app. The engine's protect and unlock functions were tested.

**3.10 Merge and split validity.** Merged and split files open in both PdfBox and PDFium with the right number of pages. They were **not** checked with an independent validator. PDFs made from Word, Excel and PowerPoint were checked with `qpdf`, which found no errors. Splitting loses bookmarks and forms because `arrange()` builds a new document from the pages.

**3.11 Compression.** Text, forms and layout stay. Pictures are resampled, so picture quality drops. Tested: a picture-heavy PDF shrank by more than 30%, and a 120 KB target was met. PDFs that are mostly text shrink very little.

**3.12 Difficult PDFs.** Scanned: yes, searchable text was added and checked. Encrypted: yes, with the limits in 3.9. Very large: **UNKNOWN**. The largest test PDF was small. Pages are drawn one at a time, but every page is opened once at the start to read its size, so files with thousands of pages may open slowly.

---

## 4. Word, Excel and PowerPoint

**4.1 Engines.** DOCX and PPTX: OmniFile's own engine (`Ooxml.kt`, `Docx.kt`, `Pptx.kt`). XLSX and XLS: Apache POI 5.2.5. Old DOC and PPT: POI, text only.

**4.2 Word.** Verified on the emulator: bold, colour, headings, lists, tables, pictures, headers and footers survive editing. The edited file was then opened by two other programs, python-docx and LibreOffice, and paragraph styles matched the original. Text boxes, charts, footnotes and tracked changes stay in the file but are **not shown**. The sample was one two-page document.

**4.3 Real formula engine?** Yes. POI's calculator runs on the phone and results update after each edit.

**4.4 Supported formulas.** POI 5.2.5 contains about **250 working functions** (about 185 classic and 66 newer ones), counted from its source. OmniFile's tests cover five: `SUM`, `AVERAGE`, `IF`, `IFERROR`, `VLOOKUP`.
- **Not available:** `XIRR`, `XNPV`, `CONVERT`, `QUARTILE`, `DATEDIF`, `LINEST`, `GROWTH`, `FILTER`, `UNIQUE`, `SORT`, `LET`, `LAMBDA`.
- **Risk:** when a formula can't be calculated, the cell shows its **last saved value with no warning**, even after its inputs have changed.

**4.5 Complex formulas.**

| Formula | Status |
|---|---|
| `VLOOKUP` | Verified on the emulator |
| `XLOOKUP`, `XMATCH`, `SUMIFS`, `COUNTIFS`, `INDEX`, `MATCH`, `IFS`, `SWITCH`, `TEXTJOIN` | Present in the library, **untested in OmniFile** |

**4.6 What survives saving a workbook.**

| Item | Status |
|---|---|
| Merged cells, frozen panes, several sheets, styles, formulas | Verified, and re-checked with openpyxl and LibreOffice |
| Charts | Expected to be kept by POI. **Unverified**: no sample contained one. Existing charts are not drawn |
| Conditional formatting | Can be created. Survival after saving is **unverified** |
| New charts made in OmniFile | Saved as pictures or PDFs, not placed in the workbook |

**Stale totals.** `Sheets.save()` never recalculates the whole workbook. Only cells drawn on screen get a fresh stored result. In the file produced by the test, the edited row held new totals while the averages row held no stored results. In the sample this is harmless, because that file asks Excel to recalculate when opened. A normal workbook doesn't always do that, so another app could show old totals.

**4.7 PowerPoint animations and transitions.** Slide transitions can be set, changed and removed (fade, push, wipe, split, cover). Only fade was tested. Object animations are only kept. They are not shown, played or edited.

**4.8 Complex Office files without loss?** **Not proven.** The design is sound: DOCX and PPTX parts you don't touch are written back exactly. But only one simple file of each type was tested. Expect the *display* to be incomplete for complex files. Converting to another format does lose formatting.

**4.9 Macros.** Never run. Kept when saving DOCM, XLSM or PPTM, removed when converting to DOCX. **Untested.**

**4.10 Unsupported features.** Usually kept in the file but not shown, often without a notice. Password-protected DOCX and PPTX files are refused with a message. Password-protected workbooks have code to open them, but are saved **without the password**. This is untested.

---

## 5. Image, video and audio engines

**5.1 Image libraries.** Android `ImageDecoder`, `Bitmap` and `Canvas`; FFmpeg for TIFF, PSD, JPEG 2000 and ICO; AndroidSVG 1.4; ExifInterface 1.3.7.

**5.2 Real layers?** Yes, while editing. Each layer keeps its own position, opacity and blend mode (13 modes) and can be reordered. They **can't be saved**. There is no project file, so layers are flattened on export and lost on exit.

**5.3 PSD layers.** No. Only the merged picture opens.

**5.4 Background removal.** Google ML Kit subject segmentation 16.0.0-**beta1**, run on the phone after Play services downloads its model. **Unverified:** it was never run. It will not work on phones without Google Play services.

**5.5 Video engine.** FFmpeg builds the picture and sound. H.264 is then encoded in one of three ways: FFmpeg with Android's encoder, Media3 Transformer 1.5.1, or older MPEG-4 as a last resort.

**5.6 Are effects really in the exported video?** Yes. A test movie combined a 2x speed clip, a reversed and rotated clip, a still picture, an animated title, a warm filter, a crossfade and music. `ffprobe` confirms H.264, 640 × 360, 113 frames, 4.53 s, with AAC sound. The effects are visible in exported frames. Subtitles use the same method as titles, but subtitle files were not tested separately.

**5.7 Hardware acceleration.** Used for playback and H.264 encoding, where the phone offers it. Effects run on the processor. **Important:** on the emulator the first method produced an empty file and the app switched to the second. A real phone will probably use the *first* method, which has never succeeded in a test.

**5.8 4K video.** Not blocked, and **untested**. Expect slow exports and heavy storage use. HDR is not converted properly, so colours may look wrong.

**5.9 Limits.** No fixed limit on length or size, apart from 60 seconds for a reversed clip. The longest test was a few seconds. The two-step export needs extra temporary space that the free-space check doesn't count.

**5.10 Codecs.**

| | Tested | Present, untested |
|---|---|---|
| **Read** | H.264, VP9, MPEG-4, WMV, FLV; MP3, AAC, FLAC, WAV, OGG, Opus, WMA | HEVC, AV1, MPEG-2, 3GP, MXF, AMR, AIFF and others in FFmpeg |
| **Write, video** | H.264, VP9, MPEG-4, WMV2, MPEG-2, GIF | None. HEVC and AV1 are not offered for export |
| **Write, audio** | MP3, AAC, FLAC, WAV, Ogg Vorbis, Opus, WMA, AIFF | None |

**5.11 Noise reduction.** A real filter runs (FFmpeg `afftdn`). The test only proves that it runs and that the length is right. How well it cleans a real recording is **UNKNOWN**.

**5.12 Offline?** Yes, completely.

---

## 6. Conversion and compression

**6.1 Working combinations.** **397 different pairs** passed on the emulator: 43 source formats and 43 target formats, from 442 successful runs of 448. The other 6 were correct refusals, such as data that isn't a table being sent to CSV. The app offers about 810 pairs in total, so roughly **413 are offered but untested**. A pass means that the result opened and was the right type. It does not mean that it looked the same as the original.

**6.2 Modular registry?** Yes. Six adapters declare 530 direct routes, and `Conversion.kt` finds a path of up to three steps. Of the verified pairs, 258 take one step, 83 take two and 56 take three.

**6.3 Does it ever just rename files?** No. Every conversion goes through an engine. The nearest case is AI to PDF, which copies out the PDF that Illustrator already stores inside the file. MP4, MOV and MKV at "original" quality move the same video into a new container without re-encoding, which is correct.

**6.4 Lossless.** The registry marks 192 pairs as lossless, 76 of them tested. Examples: images to PNG, TIFF or BMP; sound to WAV, FLAC or AIFF; CSV to TSV or XLSX; JSON to YAML; ZIP to 7Z or TAR. A lossless target can't restore quality already lost in the source. The CSV fault in section 10 breaks this promise for some CSV values.

**6.5 What is lost.**

| Conversion | Lost |
|---|---|
| PDF to DOCX | Exact layout. Paragraphs are guessed |
| PDF to XLSX | Columns are guessed from positions |
| PDF to PPTX | Everything editable. Each slide is a **picture** of the page |
| DOCX to ODT, EPUB or ODT to DOCX | Pictures and some formatting |
| DOC, RTF to DOCX | Pictures. Tables become text |
| XLSX to CSV | Formulas, styles and all sheets after the first |
| XLSX to ODS | Formulas become values |
| PPTX to PDF | Animations, charts and SmartArt |
| PSD to anything | Layers |
| PNG to JPG | Transparency |
| Any video conversion | Extra sound tracks and subtitle tracks |

**6.6 Several files at once?** Many files can be queued, but they run **one after another**.

**6.7 Does compression reduce size?** Yes, where tested: a PDF by over 30%, a JPG to under 60 KB, and an MKV to a 150 KB target. If a result isn't smaller, it is thrown away and the user is told.

**6.8 Target sizes.** Yes, for PDF, images, video and audio. If the target can't be reached, it says so. Office files are checked against the target but not tuned to it.

**6.9 Making files larger.** Images are enlarged or saved at higher quality. Sound is re-encoded at a higher rate or as WAV. Video is given a higher bitrate. PDFs get comment lines that readers ignore. Other types are refused, because padding could break them. PDF and JPG were tested.

**6.10 Checked after conversion?** Yes. Each result is reopened, and a failure is deleted. The check is **shallow**: it confirms that the file opens and isn't empty, not that the content matches.

### 35 verified conversions and their real engines

Results from `routes.csv` on the emulator. Times are for small files and say little about a phone.

| Conversion | Sample | Result | Time | Engine that did the work |
|---|---|---|---|---|
| PDF to DOCX | Application form.pdf | 1,954 B | 123 ms | PdfBox text, OmniFile Word writer |
| PDF to XLSX | Application form.pdf | 3,350 B | 1,971 ms | PdfBox text, Apache POI |
| PDF to PPTX | Application form.pdf | 15 KB | 112 ms | PDFium pictures, OmniFile slide writer |
| PDF to TXT | Application form.pdf | 41 B | 65 ms | PdfBox |
| PDF to JPG | Application form.pdf | 11 KB | 112 ms | PDFium |
| DOCX to PDF | Lab manual.docx | 692 KB | 653 ms | OmniFile Word engine, Android `PdfDocument` |
| DOCX to ODT | Lab manual.docx | 1,735 B | 211 ms | OmniFile Word engine |
| DOC to DOCX | Lab manual.doc | 3,153 B | 260 ms | POI HWPF, OmniFile Word writer |
| RTF to PDF | Lab manual.rtf | 82 KB | 223 ms | OmniFile RTF reader, via DOCX |
| ODT to PDF | Lab manual.odt | 77 KB | 299 ms | OmniFile ODT reader, via DOCX |
| EPUB to PDF | Book.epub | 123 KB | 222 ms | OmniFile EPUB reader, via DOCX |
| XLSX to PDF | Marks.xlsx | 57 KB | 246 ms | Apache POI, Android `PdfDocument` |
| XLSX to CSV | Marks.xlsx | 410 B | 118 ms | Apache POI |
| XLS to XLSX | Marks.xls | 5,763 B | 372 ms | Apache POI |
| ODS to XLSX | Marks.ods | 4,546 B | 205 ms | OmniFile ODS reader, Apache POI |
| CSV to XLSX | people.csv | 3,410 B | 65 ms | OmniFile CSV parser, Apache POI |
| CSV to JSON | people.csv | 153 B | 4 ms | OmniFile data engine |
| PPTX to PDF | Seminar.pptx | 119 KB | 106 ms | OmniFile slide engine, Android `PdfDocument` |
| PPTX to JPG | Seminar.pptx | 119 KB | 81 ms | OmniFile slide engine |
| PPT to TXT | Seminar.ppt | 208 B | 11 ms | POI HSLF |
| MD to HTML | Notes.md | 1,016 B | 7 ms | OmniFile Markdown |
| JSON to YAML | records.json | 46 B | 5 ms | kotlinx.serialization, SnakeYAML Engine |
| XML to JSON | catalog.xml | 217 B | 3 ms | OmniFile data engine |
| JPG to PNG | River evening.jpg | 1.32 MB | 552 ms | Android graphics |
| PNG to WebP | logo.png | 8,430 B | 36 ms | Android graphics |
| SVG to PNG | badge.svg | 86 KB | 141 ms | AndroidSVG |
| TIFF to JPG | print.tiff | 43 KB | 336 ms | FFmpeg decoder, Android graphics |
| GIF to MP4 | ball.gif | 9,473 B | 2,116 ms | FFmpeg, Media3 |
| MP4 to WebM | clip.mp4 | 213 KB | 1,284 ms | FFmpeg, libvpx VP9 |
| MP4 to MP3 | clip.mp4 | 146 KB | 359 ms | FFmpeg, LAME |
| AVI to MP4 | old.avi | 257 KB | 2,049 ms | FFmpeg, Media3 |
| FLV to GIF | flash.flv | 1.05 MB | 809 ms | FFmpeg |
| FLAC to MP3 | song.flac | 290 KB | 365 ms | FFmpeg, LAME |
| WMA to WAV | song.wma | 1.06 MB | 347 ms | FFmpeg |
| ZIP to 7Z | bundle.zip | 58 KB | 349 ms | Commons Compress, XZ for Java |

---

## 7. User interface, animations and haptics

**7.1 All 20 themes on every screen?** All 20 exist and use one shared colour system. **Only 5 have been seen on a device:** Arctic Silver on every screen, and Aurora, Cyberpunk, Rose Quartz and AMOLED Black on a few. The UI test also looked for Sunset, Monsoon and Saffron Dusk but saved no screenshots of them, so it did not reach them, and it still reported a pass. The other 15 are **unverified**. Word pages, sheets and slides stay white on purpose.

**7.2 Live switching?** Yes, at once and without a restart. Seen in the test.

**7.3 Is Liquid Glass real?** Yes. It captures what is behind the bar, blurs it and bends it with a shader. It is used on **floating bars and buttons**. Cards are tinted panels with a light edge and no live blur, and pop-up sheets are solid.

**7.4 Android APIs.** Yes: `GraphicsLayer`, `RenderEffect` (Android 12+) and `RuntimeShader` (Android 13+). Older versions get blur only or a solid tint. It switches off in battery saver.

**7.5 Compose animations?** Yes, throughout. No outside animation library is used.

**7.6 Shared elements?** One: a file card expands into its viewer.

**7.7 Consistent?** They share the same timing values, but coverage differs. Smoothness on a phone is **UNKNOWN**.

**7.8 Haptics connected?** Yes, in 15 source files covering every main screen. How they *feel* is unverified, because emulators don't vibrate.

**7.9 Haptic APIs.** `VibratorManager`, `VibrationEffect.Composition` (click and tick), `createPredefined` as a fallback, and `VibrationAttributes`.

**7.10 Separate controls?** Yes: four groups and three strengths.

**7.11 Reduced motion?** Yes. It follows Android's "remove animations" setting and has its own slider. The code is there, but it is untested. A full TalkBack check was never done.

**7.12 Unfinished screens?** There are no placeholders or "coming soon" labels in the code. The plainest screens are the text-only readers (DOC, ODT, RTF, PPT, ODP, MOBI, XPS) and the details screen. All wording is English only.

---

## 8. Performance and Samsung Galaxy S24 FE

**8.1 SDK levels.** Minimum 29 (Android 10), target and compile 35 (Android 15).

**8.2 ARM64.** Yes, a separate `arm64-v8a` APK, which is the right one for the S24 FE. Its native libraries are also aligned for 16 KB memory pages. **This exact file has never been run.** The tests ran the x86_64 build of the same code.

**8.3 RAM at startup.** **UNKNOWN.** Never measured.

**8.4 Installed size.** The download is 115,960,030 bytes (116 MB). Expect a little more once installed, plus your files. The exact figure is **UNKNOWN**. Code shrinking is off, so the app is bigger than it needs to be: 65 MB of it is app code.

**8.5 Large documents.** PDF and video are read in pieces. Word, Excel, PowerPoint and text files are not.

**8.6 Loaded fully into memory?**

| Type | Fully in memory? | Limit |
|---|---|---|
| PDF | No, spills to disk past 60 MB | None set |
| DOCX, PPTX | **Yes** | 400 MB, see section 9.6 |
| XLSX | **Yes**, needs many times the file size | None set. Large workbooks may fail |
| Text and code | **Yes** | 40 MB to open, 3 MB in the code editor |
| Images | **Yes** | About 50 megapixels. The editor uses 4096 pixels |
| Video, audio, archives | No | Free storage |

**8.7 Caching and background work.** Yes: a page image cache, Coil for thumbnails and WorkManager for long jobs, with progress and cancel. Android 15 limits this kind of background job to six hours a day.

**8.8 Memory leaks.** None known, but **nobody has looked**. There was no profiling and no leak detector.

**8.9 Scoped storage.** Partly. Files opened from other apps or the system picker work without special access. Browsing the whole phone needs "All files access", which Google Play allows only for certain kinds of app.

**8.10 Tested on a physical S24 FE?** **No.** No physical phone of any kind.

**8.11 What was tested.** An Android 14 x86_64 emulator with software graphics. Cold start took 0.7 to 1.2 seconds there. It dropped almost every frame, which says nothing about a real phone.

**8.12 One UI problems.** None known, because One UI was never tested. Worth checking: background job limits, Samsung's fonts, gesture navigation and vibration strength.

---

## 9. Security and privacy

**9.1 Local processing?** Yes, all of it.

**9.2 Uploads?** None. No code in OmniFile sends a file anywhere.

**9.3 External calls?** OmniFile's own code makes none, and web previews block the network. But the APK does hold the **internet permission**, added by Google's ML Kit, which can send Google usage and performance figures about itself. The app's privacy text says "no analytics" and doesn't explain this. It should.

**9.4 Temporary files deleted?** **Not always.** Most are removed. These can stay in private storage until the user clears them: decrypted PDFs, converted playback copies, files opened from archives, mail attachments, and copies of files shared into the app.

**9.5 Processed securely?** Mostly. Nothing is executed, XML attacks are refused, web previews run no scripts, and saves are written aside and then swapped in. The weak points are 9.4, 9.6 and 9.7.

**9.6 Malicious archives.** Good protection for archives, tested with a path attack and a small bomb: limits on total size, number of files, compression ratio and memory. **Gap:** for DOCX and PPTX, `Ooxml.kt` trusts the size written in the file, so a crafted document can get past the limit and crash the app.

**9.7 Password storage.** **No. This is a real fault.** `JobSpec` is saved as readable JSON in the `task` table of `omnifile.db`, including PDF and ZIP passwords. Other apps can't normally read it and backups are off, but it should never be stored.

**9.8 Permissions.** `MANAGE_EXTERNAL_STORAGE` is powerful but fits a file manager, and it is optional. `INTERNET` comes from a library. The rest are ordinary: notifications, vibration, background work and storage on older Android versions.

**9.9 Analytics?** None in OmniFile. See 9.3 for ML Kit.

**9.10 Keys or secrets.** No API keys were found in the APK or source. But the **signing key and its password are public** in `keystore/sideload.p12`. Anyone could build a harmful "update" that Android accepts over your installed copy. Install only from your own release page, and replace the key before sharing the app.

---

## 10. Build status and release readiness

**10.1 Does it compile?** Yes, all three modules.

**10.2 Last successful build.** 30 December 2026, commit `3743f54`, on GitHub Actions: `BUILD SUCCESSFUL in 6m 11s`, 166 tasks.

**10.3 Unit tests run?** Yes, 19.

**10.4 Integration tests run?** Yes: 19 engine tests and 18 screen flows on an emulator.

**10.5 Results.**

| Suite | Passed | Failed |
|---|---|---|
| Unit tests | 19 | 0 |
| Engine tests on the emulator | 19 | 0 |
| Conversion runs | 442 | 0, plus 6 correct refusals |
| Screen flows on the release build | **17** | **1**: `c_pdfPagesAndForm` |

- The failed flow could not find "Edit text" in the toolbar. It passed two commits earlier, so the test script is the likely cause, but **that is not proven**.
- Several flows only take screenshots and check that the app didn't crash. They are weaker than "passed" suggests.
- **The build pipeline has a hole.** The screen job reports success even when a flow fails, and the release job doesn't wait for device tests. That is how this release went out with a failing flow.

**10.6 Installable APK?** Yes. It was installed on the emulator in its x86_64 form.

**10.7 Exact location.**
`https://github.com/Akshatsaini702/OMNIFILE/releases/download/v0.9.0/OmniFile-0.9.0-arm64-v8a.apk`
SHA-256: `85e159369388378fafac6b3db7edc08585b2b15efb1fa6c3012d6139f0a6afaa`

**10.8 Debug or release?** Release, not debuggable.

**10.9 Signed?** Yes, APK Signature Scheme v2, with the self-made public key from 9.10. It can't be used as it is for Google Play.

**10.10 Warnings and errors.** No Kotlin warnings. One notice says some native libraries could not be stripped of extra data. No crashes in the logs.

### 10.11 The 20 features most likely to fail in real use

Ranked by my judgement, from the evidence above.

| # | Feature | Why |
|---|---|---|
| 1 | Large Excel files | The whole workbook is loaded into memory |
| 2 | Video export on a real phone | The likely encoder path has never succeeded in a test |
| 3 | 4K or long video export | Never tested, and needs uncounted storage |
| 4 | Editing text in ordinary PDFs | Font is replaced, one line at a time |
| 5 | Background removal | Beta library, download needed, never run |
| 6 | Camera document scanner | Beta library, never run with a camera |
| 7 | PDF to Word on complex layouts | Layout is guessed |
| 8 | PDF to Excel | Columns are guessed |
| 9 | RAR archives | RAR5 is refused, RAR4 is untested |
| 10 | HEIC photos | Never tested |
| 11 | Camera raw photos | Preview only, never tested |
| 12 | Forms and bookmarks after page changes | They are dropped |
| 13 | Redacting forms | Values can remain |
| 14 | Complex PowerPoint slides | Charts and SmartArt are not drawn |
| 15 | Complex Word documents | Text boxes, footnotes and charts are not shown |
| 16 | Hindi recognition on real scans | Only one clean phrase was tested |
| 17 | Long jobs on One UI | Background limits untested |
| 18 | HDR phone video | No proper colour conversion |
| 19 | Password-protected workbooks | Untested, and saved without the password |
| 20 | Unsaved work after switching apps | Lost if Android ends the app |

### 10.12 The 10 biggest technical limitations

1. No testing on a physical phone.
2. Office files and images are held fully in memory.
3. PDF text editing can't reuse the original fonts or reflow paragraphs.
4. Page operations rebuild the PDF and drop its structure.
5. The Office display skips charts, SmartArt, text boxes and animations.
6. PDF conversion depends on guessing the layout.
7. No saved projects and no recovery for images or video.
8. The picture editor works at up to 4096 pixels, yet the export sheet says "Exports at full size" (`ImageEditor.kt`, lines 180 and 355).
9. Conversion checks confirm that a file opens, not that its content is right.
10. Dense code, one shared view model and few tests make changes risky.

### 10.13 Production readiness

**Not ready.** It is suitable for you and a few informed testers, working on **copies** of files.

| Audience | Ready? |
|---|---|
| Your own testing on copies | Yes |
| Trusted testers | Yes, once the "before release" list is done |
| Confidential documents | **No** |
| Google Play or paid users | **No** |

### Known bugs

| ID | Severity | Bug | Where | Evidence |
|---|---|---|---|---|
| B1 | High | Job passwords stored in plain text | `work/Tasks.kt`, `data/Store.kt` | Confirmed in code |
| B2 | High | Redaction leaves form values, bookmarks, metadata, attachments | `PdfOps.kt`, `burn()` | Code reading |
| B3 | High | Page operations drop bookmarks and forms | `PdfOps.kt`, `arrange()` | Code reading |
| B4 | High | Protected PDFs and workbooks are saved without their password, with no notice | `Open.kt` line 71, `Sheets.kt` `save()` | Code reading |
| B5 | High | Stored totals can be out of date after saving | `Sheets.kt` line 134 | Partly confirmed in output |
| B6 | High | `12D`, `5f` and `1E5` become numbers when a CSV is opened, and saving the CSV writes the changed value | `Sheets.kt` `fill()` and `set()` | Code reading, rule confirmed |
| B7 | High | Public signing key | `keystore/` | Confirmed |
| B8 | Medium | A formula that can't be calculated shows an old value with no mark | `Sheets.kt`, `display()` | Code reading |
| B9 | Medium | Size limit for DOCX and PPTX can be bypassed | `Ooxml.kt` | Code reading |
| B10 | Medium | Decrypted and temporary copies are left behind | `cache/work` | Code reading |
| B11 | Medium | Large photos shrink to 4096 pixels on export, though the app says "full size" | `ImageEditor.kt` | Confirmed in code |
| B12 | Medium | No warning before breaking a digital signature | PDF save path | Code reading |
| B13 | Medium | Compressing an SVG turns it into a JPG | `Jobs.kt` line 103 | Code reading |
| B14 | Medium | Releases publish even when device tests fail | `.github/workflows/build.yml` | Confirmed |
| B15 | Medium | Saving a CSV can cut off columns that first appear after row 5,000 | `Sheets.kt` `cols()` | Code reading |
| B16 | Low | Edit-text screen test fails on the released build | `AppTest.kt` | Confirmed |
| B17 | Low | The status document names the wrong failed test | `DEVELOPMENT_STATUS.md` line 10 | Confirmed |

---

## 11. Dependencies

| Library | Version | Used for |
|---|---|---|
| Kotlin / KSP | 2.0.21 / 2.0.21-1.0.28 | Language, code generation |
| Android Gradle Plugin / Gradle | 8.7.3 / 8.11.1 | Build |
| Compose BOM | 2024.12.01 | User interface |
| AndroidX core-ktx / activity-compose | 1.15.0 / 1.9.3 | Base |
| Lifecycle / Navigation Compose | 2.8.7 / 2.8.5 | View model, screens |
| Hilt / hilt-navigation-compose | 2.52 / 1.2.0 | Injection |
| Room / DataStore | 2.6.1 / 1.1.1 | Activity and recents, settings |
| WorkManager | 2.10.0 | Background jobs |
| Coil | 2.7.0 | Thumbnails |
| Media3 (ExoPlayer, Transformer) | 1.5.1 | Playback, H.264 export |
| FFmpegKit full (`com.antonkarpenko`) | 2.2.3 | Video, sound, some images |
| PdfBox-Android (`com.tom-roush`) | 2.0.27.0 | PDF editing |
| Apache POI (poi, ooxml, scratchpad) | 5.2.5 | Excel, old Office |
| Aalto XML / StAX API | 1.3.3 / 1.0-2 | XML for POI |
| Commons Compress / XZ / zstd-jni | 1.27.1 / 1.10 / 1.5.6-8 | Archives |
| Zip4j / Junrar | 2.11.5 / 7.5.5 | Encrypted ZIP / RAR4 |
| AndroidSVG / ExifInterface | 1.4 / 1.3.7 | SVG / photo details |
| SnakeYAML Engine / ZXing | 2.9 / 3.5.3 | YAML / QR codes |
| kotlinx serialization / coroutines | 1.7.3 / 1.9.0 | JSON / background work |
| ML Kit text recognition, Latin and Devanagari | 16.0.1 | Text recognition |
| ML Kit document scanner | 16.0.0-**beta1** | Camera scanning |
| ML Kit subject segmentation | 16.0.0-**beta1** | Background removal |
| JUnit / AndroidX JUnit / runner / UiAutomator | 4.13.2 / 1.2.1 / 1.6.2 / 2.3.0 | Tests only |

Haze 1.2.2 is listed in the version file but not used. I did not check these versions against a list of known security problems, so that is **UNKNOWN**. Run a dependency scan before release.

---

## 12. Licensing

This is a technical reading, not legal advice.

| Item | What it means |
|---|---|
| FFmpegKit, LGPL 3.0 | Commercial use is allowed. The build settings inside the APK show no GPL or non-free parts. You must include the licence text, offer the matching source and let users replace the library. **The APK shows only licence names, so this is not yet met** |
| Junrar, UnRar licence | May not be used to make a RAR compressor. OmniFile doesn't |
| Apache 2.0, MIT, BSD libraries | Allowed. Notices must be included in full |
| ML Kit | Google's terms apply |
| Video and sound formats (H.264, AAC) | Commercial distribution may need patent licences. Ask a lawyer |
| Fonts | SIL Open Font Licence. Texts are in `docs/`, not in the app |
| OmniFile itself | **There is no `LICENSE` file.** The code is public to read, but nobody has clear permission to use it |
| Google Play | "All files access" needs Google's approval |

---

## 13. What each module does

| Module | Main files | Does | Status |
|---|---|---|---|
| Detection | `Detector.kt`, `Format.kt` | Finds the real type | Verified on 48 formats |
| PDF | `PdfOps.kt`, `PdfScreen.kt` | View, mark up, edit, pages, forms, protect | Mostly verified. B2, B3 and B4 open |
| Word | `Docx.kt`, `Word.kt` | View and edit DOCX | Verified on one document |
| Excel | `Sheets.kt`, `Sheet.kt` | Grid, formulas, styles, charts as pictures | Verified on small files. B5, B6 and B8 open |
| PowerPoint | `Pptx.kt`, `Slides.kt` | Edit text, shapes, pictures, transitions; present | Verified on one deck |
| Images | `Images.kt`, `ImageEditor.kt` | Adjust, crop, layers, text, brush | Verified, except cut-out |
| Video and audio | `Media.kt`, `Phone.kt`, `MediaUi.kt` | Timeline, trim, effects, export | Verified on clips of a few seconds |
| Conversion | `Conversion.kt`, `Adapters.kt` | Route finding and converting | 397 of about 810 pairs verified |
| Archives | `Archives.kt` | Create, open, extract | ZIP, 7Z and TAR verified. RAR and ISO not |
| Text recognition | `Ocr.kt` | English and Hindi text | Verified lightly |
| Text and code | `Texts.kt`, `Code.kt` | Edit, check, format, preview | Engine verified. Saving from the screen not checked |
| Jobs | `Jobs.kt`, `Tasks.kt` | Queue, progress, cancel | Verified in part. B1 open |
| Design | `design/*.kt`, `Haptics.kt` | Themes, glass, motion, haptics | 5 of 20 themes seen. Feel unverified |

---

## 14. Recommended improvements

**First: safety and data**
1. Stop saving passwords with jobs, and erase the ones already stored.
2. Clean form values, bookmarks, metadata and attachments when redacting, with a test that searches the raw file.
3. Keep bookmarks and forms when changing pages, or warn first.
4. Save protected files with their password, or ask the user.
5. Recalculate workbooks before saving, and mark formulas that can't be calculated.
6. Read CSV values as numbers only when they are plainly numbers.
7. Delete decrypted copies on close and at start.
8. Count real bytes in the Office size limit.
9. Make a new private signing key. Everyone will have to uninstall and reinstall once.

**Second: proof**
1. Test on your S24 FE with real files: large workbooks, long PDFs, HEIC photos, 4K video and Hindi scans.
2. Add real samples for the 67 untested formats, or label them "experimental".
3. Stop a release when any device test fails.
4. Measure memory, smoothness and leaks.

**Third: quality**
1. Reformat the code, and split large screens and the shared view model.
2. Save unfinished edits, image layers and video projects.
3. Turn on code shrinking.
4. Bundle full licence texts, add a `LICENSE` file and correct the privacy text.
5. Export pictures at their real size.

---

## Executive summary

**A. What is genuinely working?** On an emulator, with small files:
- Opening 48 formats and 397 conversion pairs.
- Editing and saving PDF, Word, Excel, PowerPoint, JPG, MP4 and MP3 files.
- PDF merge, split, watermark, forms, passwords and compression.
- English text recognition, and basic Hindi.
- ZIP, 7Z and TAR archives, with attack protection.
- Liquid glass, live theme switching and background jobs.

**B. What is implemented but unverified?** 67 formats, including HEIC, AVIF, PSD, camera raw, RAR and ISO. About 413 conversion pairs. Background removal, the camera scanner, macros, 15 themes, haptic feel, 4K video, large files, and everything specific to a real phone or One UI.

**C. What is incomplete?** PDF text editing, the display of complex Office files, DICOM and DWG, certificate signatures, saved projects, accessibility checks, licence notices and languages other than English.

**D. What is broken?** Password storage, full redaction of forms, bookmarks and forms after page changes, passwords on edited files, stored workbook totals, some CSV values, "full size" picture export and the release safety check. One screen test fails on the released build.

**E. What must be fixed before release?** Items 1 to 9 under "Safety and data", then a full test on a real S24 FE, a pipeline that blocks failed tests, complete licence notices and an honest privacy text.

**F. What should be the next development phase?** A **reliability phase with no new features**. Fix the nine safety items, each with a test. Test on your S24 FE with your own real files. Then either prove or relabel the untested formats. Only after that is it worth adding more.
