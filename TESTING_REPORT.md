# Test report

Version 0.10.0, 30 December 2026.

**Tested on an Android 14 emulator only.** It has the screen shape of a Galaxy S24 FE but no graphics chip, vibration motor, camera or hardware video encoder. No physical phone was used.

## What ran

| Tests | Count | What they do |
|---|---|---|
| Plain JVM tests | 29 | Formulas, CSV, archives, hostile files, data formats |
| Engine tests on the emulator | 31 | Work on real files, then reopen and check the results |
| Screen tests on the emulator | 23 | Drive the finished release app from outside, as a person would |
| Signing handover | 1 | Moves the finished APK to a throwaway key and checks it |

All of them pass in the run that built this release. A release can't be published otherwise. A screen test that fails gets one second try, because the emulator draws slowly.

The 75 sample files come from LibreOffice, python-docx, openpyxl, python-pptx, ReportLab, Pillow and FFmpeg, not from OmniFile. They are small and clean. Files from the wild are messier.

## Results

**Opening:** all 75 samples opened without a crash.

**Converting:** 611 routes were tried. 605 produced a file that was reopened and checked. Six were refused correctly, because the data wasn't a list.

**Compressing:** 22 files, seven settings each. No setting ever claimed a size it didn't reach. All 125 output files that independent tools can read were checked with qpdf, Poppler, FFmpeg, Pillow, python-docx, openpyxl, python-pptx and py7zr. None was damaged.

| File | Before | Extreme | Aiming for 5 KB | Aiming for 1 KB |
|---|---|---|---|---|
| Photo, JPG | 216.8 KB | 6.5 KB | 4.9 KB | 988 B, 164 × 123 pixels |
| Photo, HEIC | 16.0 KB | 3.0 KB | 5.0 KB | 1,000 B |
| Research paper, PDF, 6 pages | 30.8 KB | 8.7 KB | 4.1 KB, as pictures | **Missed:** 1,028 B |
| Scanned page, PDF | 54.6 KB | 16.4 KB | 2.3 KB | 953 B |
| Lab manual, DOCX | 60.1 KB | 39.3 KB | **Missed:** 35.6 KB | **Missed:** 35.6 KB |
| Seminar, PPTX | 56.9 KB | 38.5 KB | **Missed:** 34.9 KB | **Missed:** 34.9 KB |
| Clip, MP4, 6 seconds | 149.8 KB | 44.8 KB | 4.9 KB | **Missed:** 1,159 B |
| Song, MP3, 12 seconds | 96.6 KB | 35.2 KB | **Missed:** 6.5 KB | **Missed:** 6.5 KB |

At 1 KB a file opens, but little of it can be recognised. PDF text is unreadable, and a photo is thumbnail-sized. Office files keep all their text, so they have a floor.

**Large files:**

| Task | Time on the emulator |
|---|---|
| Reverse a 600-page PDF | 0.6 s |
| Lossless compression of that PDF, 764 KB to 572 KB | 2.2 s |
| Write a workbook with 20,000 rows | 18 s |
| Open, edit and save it | 10.5 s |

**Resting screens:** 16 screens were left alone for six seconds each. None kept drawing.

## Faults these tests found, now fixed

- WebM videos were written with colour settings that decoders reject. 0.9.0 very likely has the same fault.
- Extreme compression could make a video larger than High did.
- Very small sound targets produced silence.
- Packing 7Z and XZ ran out of memory.
- Blacking out text in a password-protected PDF failed.
- Empty screens animated for ever, which costs battery.
- On a slow start, a file opened from another app was dropped and the home screen appeared instead.
- After scrolling, toolbar buttons and themes could go missing from what TalkBack can reach. Short rows are fixed and checked. The file list is checked too.
- "To a size" was hidden past the edge of the screen.

## Not tested

- Any physical phone, so also: how vibration feels, smoothness with full glass, battery, heat, hardware video encoding, the camera scanner
- 4K or long video, HDR video
- Hindi recognition beyond one clean phrase, and any handwriting
- PDFs with certificate signatures
- RAR, camera raw, Kindle, Outlook and the other formats marked experimental in [FORMAT_SUPPORT_MATRIX.md](FORMAT_SUPPORT_MATRIX.md)
- Updating an installed 0.9.0 to 0.10.0, and updating across a signing key change
- A full pass with TalkBack

## Checklist for the Galaxy S24 FE

About 20 minutes. Note the step number for anything that goes wrong, and take a screenshot.

1. Install 0.10.0 over 0.9.0. Your theme and recent files should still be there.
2. In Settings, set glass strength to 100%, then scroll Files and Home quickly. It should stay smooth.
3. Tilt the phone. The light on the glass should move gently.
4. Try Light, Medium and Strong haptics. Each should feel different. Turn off Sliders and dials: a slider should go quiet, buttons should not.
5. Turn off touch vibration in Android's settings. The app should go quiet too.
6. Turn on battery saver. Glass should become plain, and nothing should be hard to read.
7. Open a photo from your gallery, crop it, add text and export. The copy should have the size you cropped to.
8. Compress that photo to 100 KB, then to 1 KB. Read the report each time.
9. Open one of your own PDFs. Highlight something, save a copy and open it in another app.
10. Protect a PDF, open it with the password, change it and save. The new copy should still ask for the password.
11. Black out a line in a copy of a PDF. Open the result in another app and search for the hidden words.
12. Open one of your own workbooks, change a number and save a copy. Compare the totals in Excel.
13. Scan a paper page with the camera, then read its text. Try a Hindi page as well.
14. Export a one-minute 4K video at 1080p. Note the time and whether the phone gets hot.
15. Start a long job, lock the phone and wait five minutes. The job should finish.
16. Use the app for ten minutes, then look at its battery use in Android's settings.
