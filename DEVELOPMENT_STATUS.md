# Development status

Version 0.11.0, 31 December 2026.

Four words are used the same way in every document here:

- **Verified:** run on the Android 14 emulator with real files, by a test that fails if the result is wrong.
- **Partial:** works, with a limit that is named.
- **Experimental:** the code is there, but nobody has proved it works.
- **Unsupported:** not there.

**Nothing has been verified on a physical phone.** That includes the Galaxy S24 FE this app is aimed at. The checks to run on one are at the end of [TESTING_REPORT.md](TESTING_REPORT.md).

## What works

| Area | State | What to know |
|---|---|---|
| Opening files | Verified for 64 of 115 formats | See [FORMAT_SUPPORT_MATRIX.md](FORMAT_SUPPORT_MATRIX.md). 41 more are experimental, 10 show details only |
| Compression | Verified | Five levels and a target size. A target can be impossible, and the app then says so |
| Conversion | Verified for the 605 routes that were run | Six more were refused correctly. Routes without a test are experimental |
| PDF viewing, search, marking, forms, pages | Verified | |
| Naming new files | Verified | For every tool and for saving or exporting from the editors. The quick "convert and edit" buttons and extracting from inside an archive still choose a name themselves |
| PDF repair | Verified | Lost contents can't be brought back. The app names the pages that are blank or incomplete |
| PDF redaction | Verified | Redacted pages become pictures, so their text can't be selected any more |
| PDF text editing | Partial | One line at a time, and the font may change |
| Text recognition | Partial | Latin scripts and Hindi. Hindi was tested on one clean phrase. No handwriting |
| Word editing | Partial | Text boxes, footnotes and charts are kept but not shown. No page layout while editing |
| Excel editing | Partial | Existing charts are kept but not shown. New charts are saved as pictures. No pivot tables |
| PowerPoint editing | Partial | Charts, SmartArt and animations are kept but not shown |
| Picture editor | Verified for adjust, filters, text, layers, crop, selection and brush | No healing brush or curves |
| Subject cut-out, camera scanner | Experimental | Both need Google Play services and a real camera or download |
| Video editor | Verified for split, text and export | One track. Encoding on a phone's own chip is experimental |
| Sound editor | Verified | One track |
| Archives | Verified for ZIP, 7Z, TAR family, ISO | RAR4 is experimental, RAR5 unsupported |
| Protected files | Verified | Protected Word and PowerPoint files are unsupported |

## Design

| Part | State | What to know |
|---|---|---|
| Liquid glass | Verified to draw correctly | Bending and mirroring need Android 13. Android 12 gets blur, older versions a solid tint. Battery saver turns it off |
| 20 themes, light, dark, system, own accent and background | Verified for 10 themes on screen | The rest share the same code |
| Glass controls | Verified | Strength, blur, transparency, highlights, tilt light, roundness and glow, with a live preview |
| Haptics | Experimental | The code calls the right effects and adapts to the motor. How it feels can only be judged by hand |
| Smoothness | Experimental | The emulator draws without a graphics chip, so it says nothing about a phone |
| Resting screens | Verified | 16 screens draw nothing while nobody touches them |
| Accessibility | Partial | Labels, large text and spoken messages are in place. No full TalkBack pass was done |

## Unsupported

Certificate signatures. PDF/A. Any RAR5, and creating RAR. DWG, STEP and other CAD formats. XLSB. Photoshop layers. EPS. Copy-protected books. Pivot tables, tracked changes, video keyframes. Cloud and network drives.

## Would need a paid library

| Feature | Typical library |
|---|---|
| Faithful Word and PowerPoint layout with charts and SmartArt | Aspose, Syncfusion or Apryse |
| Paragraph-level PDF editing, certificate signing, PDF/A | Apryse or Nutrient |
| DWG | Open Design Alliance |
| Handwriting recognition in documents | MyScript |

None is included, and no trial keys were used.

## Only the owner can do these

1. **Make a private signing key.** Steps are in [docs/SIGNING.md](docs/SIGNING.md). Do this before sharing the app widely.
2. **Choose a licence** for OmniFile's own code.
3. **Test on the Galaxy S24 FE** with the checklist in [TESTING_REPORT.md](TESTING_REPORT.md).

For Google Play as well: Google restricts all-files access to file managers and reviews each request, and the APK of about 115 MB would need an app bundle.

## Corrections to earlier versions of this page

- 0.9.0 listed MP4 to WebM as working. Its files used a colour setting that decoders reject, and the check at the time only read the file's header. WebM files made by 0.9.0 may not play. Every video is now decoded before it is accepted.
- 0.9.0 gave scores out of 10. They rested on opinion, so they are gone. The table above says what was tested instead.

## Next

1. Fix what the phone test shows, first of all smoothness with full glass and video encoding.
2. Word page layout, footnotes, tracked changes. Editable PowerPoint notes.
3. Charts inside workbooks. RAR5.
