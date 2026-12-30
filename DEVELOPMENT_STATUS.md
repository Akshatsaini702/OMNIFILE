# Development status

Version 0.9.0, 30 December 2026.

## How it was tested

- **Engine, on an Android 14 emulator:** 19 tests, all passing. Files were made by LibreOffice, python-docx, openpyxl, python-pptx, ReportLab, Pillow and FFmpeg, not by OmniFile.
- **Conversions:** 448 tried, 442 produced a file that was reopened and checked. The other 6 are correct refusals: an object that isn't a list can't become a CSV or JSON Lines file.
- **Plain JVM tests:** 19, all passing.
- **Release APK, driven from outside:** opening all 56 sample files, editing and saving in each main editor, converting, exporting video, themes, large text and landscape. 18 flows; in the last full run 17 passed, and the image editor flow stopped because the test did not scroll the toolbar far enough. That flow passed in an earlier run, crop and export included.
- **Not tested:** a physical phone, a Galaxy S24 FE included. That leaves real haptics, camera scanning, subject cut-out, hardware video encoding speed, battery use, and frame rate with full glass unproven. The emulator draws in software, so its frame times say nothing useful.

## Scores

Out of 10, against the original brief. 9.5 was the target. **It has not been reached for every feature**, and the reason is given wherever it falls short.

| Area | Score | What holds it back |
|---|---|---|
| Design system, themes, liquid glass | 9.3 | Real refraction on Android 13 and later only. Smoothness unmeasured on a phone |
| Home, files, search | 9.0 | No cloud drives, no network folders, no recycle bin |
| PDF | 8.7 | No certificate signatures. Text editing works line by line, not whole paragraphs |
| OCR and scanning | 8.3 | English and other Latin scripts, plus Hindi. No handwriting. Scanner untested on a camera |
| Word | 8.2 | Text boxes, charts and footnotes are kept in the file but not shown. No tracked changes. Not laid out in pages while editing |
| Excel | 8.5 | Charts are saved as pictures, not put in the workbook. No pivot tables |
| PowerPoint | 8.0 | Charts, SmartArt and animations are kept but not shown. Notes can be read, not edited |
| Image editor | 8.8 | No healing brush, curves or Photoshop layers. Cut-out needs a one-time model download |
| Video editor | 8.4 | One video track, transitions preview only in the export, no keyframes |
| Audio | 8.8 | One track at a time |
| Code | 8.7 | No code folding or completion. 3 MB limit |
| Converter | 9.2 | Limits per route are shown before converting |
| Compressor | 9.0 | A target size can be missed by hardware video encoders; it then says so |
| Archives | 8.8 | No RAR5. Files inside open as copies |

## Works

Format detection by content; 100+ registered formats; PDF view, search, mark up, draw, text, sign by hand, redact (text really removed), forms, page editing, merge, split, crop, watermark, passwords, compress, repair, compare; OCR and searchable PDFs; Word, Excel and PowerPoint editing that leaves untouched parts of the file alone; layered image editing; video timeline with text, pictures, music, transitions and subtitles; audio trim, speed, fades, noise reduction and tags; code editing with checks and formatting; archives with passwords; background work with real progress and cancel; duplicates finder; QR codes; metadata removal.

## Not supported

Certificate digital signatures. PDF to SVG. PDF/A. RAR5, and creating any RAR. DWG, STEP and other CAD formats. Password-protected Word and PowerPoint files. XLSB. Native charts inserted in workbooks. Photoshop layers. EPS. Copy-protected Kindle books. Pivot tables, tracked changes, video keyframes.

## Would need a paid library

| Feature | Typical library |
|---|---|
| Faithful Word and PowerPoint layout with charts and SmartArt | Aspose, Syncfusion or Apryse |
| Paragraph-level PDF editing, certificate signing with a user interface, PDF/A | Apryse or Nutrient |
| DWG | Open Design Alliance |
| Handwriting recognition in documents | MyScript |

None is included, and no trial keys were used.

## Privacy

Files are processed on the phone. There are no accounts, analytics or API keys in the code. ML Kit, a Google library, may download models and send Google technical usage figures about itself. All-files access is optional.

## Before a store release

- Replace the public sideloading key with a private one.
- Google Play restricts all-files access to file managers and similar apps and reviews each request.
- The APK is about 115 MB, mostly FFmpeg and the text recognition models. An app bundle and code shrinking would reduce it.

## Next phase

1. Test on a Galaxy S24 FE and fix what shows up: frame rate with glass at 100%, hardware encoder, scanner, haptics.
2. Word: page layout view, footnotes, tracked changes. PowerPoint: charts, editable notes.
3. Native Excel charts. PDF certificate signatures. RAR5. Healing brush.
