# OmniFile master implementation plan

Written 30 December 2026 against commit `3743f54` (0.9.0). Target version: 0.10.0.

The brief asked for this plan to be approved before any code changed. The owner then waived that step in writing, so building starts straight after this document. Nothing here is a claim that something already works. Results go in `TESTING_REPORT.md`.

## 1. Assessment of the existing app

OmniFile 0.9.0 is a working test build: 42 source files, 3 modules, 115 registered formats. On an emulator, 48 formats opened and 397 conversion pairs passed. It has never run on a phone. The full findings are in `OMNIFILE_TECHNICAL_AUDIT_0.9.0.md`.

## 2. Architecture and module dependencies

`:uitest` drives the release APK. `:app` (Compose screens, one view model, Room, DataStore, WorkManager) depends on `:engine` (all file processing, no interface code). This split stays. New work goes into new files where possible:

| New file | Purpose |
|---|---|
| `engine/PdfTree.kt` | Page changes that keep bookmarks, forms and links |
| `engine/PdfPack.kt` | Writes compact PDFs: shared duplicates, object streams, better Flate |
| `engine/Shrink.kt` | Every compression method and the target-size search |
| `engine/Palette.kt` | Indexed PNG writer and colour reduction |
| `app/data/Vault.kt` | Keystore-encrypted, short-lived job passwords |
| `app/ui/Sheets glass host` (in `Kit.kt`) | Glass bottom sheets, menus and dialogs |
| `app/design/Light.kt` | Light direction from the phone's tilt |

## 3 and 4. Files to change, and how sure each defect is

| # | Defect | Status before work | Where |
|---|---|---|---|
| 1 | Passwords in plain text in Room | Confirmed | `Tasks.kt`, `Store.kt` |
| 2 | Signing key and password public | Confirmed | `keystore/`, `app/build.gradle.kts` |
| 3 | Redaction leaves form values, bookmarks, metadata, attachments | Suspected, from code | `PdfOps.burn` |
| 4 | Edited protected PDFs and workbooks lose their password | Suspected, from code | `Open.kt`, `PdfOps.save`, `Sheets.save` |
| 5 | Decrypted and temporary copies stay behind | Suspected, from code | `Open.kt`, `Files.kt`, `Main.kt` |
| 6 | DOCX/PPTX size limit trusts the file's own numbers | Suspected, from code | `OpcPackage.open` |
| 7 | Stored formula results go stale | Partly confirmed | `Sheets.save` |
| 8 | CSV text turned into numbers | Rule confirmed | `Sheets.fill`, `Sheets.set` |
| 9 | Page changes drop bookmarks and forms | Suspected, from code | `PdfOps.arrange` |
| 10 | Pictures exported at 4096 pixels at most | Confirmed | `ImageEditor.kt` |
| 11 | SVG compression makes a JPG | Suspected | `Jobs.compress` |
| 12 | Releases publish with failing tests | Confirmed | `build.yml` |

Found while planning, not in the audit:

| # | Defect | Where |
|---|---|---|
| 13 | A CSV that uses `;` is saved back with `,` | `Sheet.kt` |
| 14 | Whole numbers of 12 to 15 digits, such as phone numbers, are saved to CSV as `9.19812E+11` | `Sheets.csv` |
| 15 | The XML safety check reads only the first 2,000 bytes, so a hidden document type can pass it | `Ooxml.kt` |
| 16 | PDFs with only an owner password can't be edited at all, and give a vague error | `PdfOps.save` |
| 17 | The owner password made for "Protect" comes from the clock, not from a secure random source | `PdfOps.protect` |

Each fix gets a test that would fail on 0.9.0.

## 5. Security remediation

- **Job passwords.** Removed from the saved job. Held in a file encrypted with an AES-256-GCM key in the Android Keystore, and deleted when the job ends. If the password is gone, the job stops instead of making an unprotected file. Old rows are cleaned on first start, and the database is compacted so that the old text doesn't linger.
- **Redaction.** The page becomes a picture, as now. Then fields on it, bookmark titles that point to it or repeat hidden words, metadata, attachments and scripts are removed. The result is reopened and checked, and is deleted if anything is left.
- **Protection.** Saving keeps the password and permissions. If the owner forbids changes, saving is refused. Workbooks are encrypted again with the same password. If that fails, nothing is saved.
- **Temporary files.** Decrypted copies are deleted on close. Everything left over is swept at the next start.
- **Limits.** Sizes are counted while reading, never trusted.
- **Network.** The internet permission that Google's library adds is removed, so the app itself can't connect to anything.
- **Originals.** Compression, conversion and page tools always write new files. "Replace the original" stays an explicit choice, written aside first and checked.

### Signing key

| Item | What it is | Public? |
|---|---|---|
| Certificate | Proves who signed an APK. Meant to be public | Yes, harmless |
| Private key in `keystore/sideload.p12` | Lets its holder sign updates | **Yes, and it should not be** |
| Password `omnifile` | Opens that file | **Yes** |

Every release so far was signed with this key. Replacing it outright would force everyone to uninstall. Android supports a better way (APK Signature Scheme v3 key rotation, which works on every version OmniFile supports): the old key vouches for a new one, so installed copies update normally.

The new key must be private to the owner, so it can't be created by the build or placed in the repository. The build will use it as soon as the owner adds it to GitHub's secret storage, and `docs/SIGNING.md` gives the steps. Until then, releases keep the old key and say so. Deleting the old key from the repository would not help, because it is already public and is needed for the handover.

## 6. Data migration and compatibility

- Database stays at version 1. No table changes, so nothing is wiped.
- New settings have defaults, so old settings still load.
- Same signing key, higher version code: 0.10.0 installs over 0.9.0.
- The old compression level names still work for jobs that are waiting.

## 7. Compression architecture

One entry point, `Shrink.run`, returns a file **and** a report: original size, target, actual size, saving, whether the target was met, what was done and what was lost.

| Level | Meaning |
|---|---|
| Lossless | Content is identical. Only waste is removed |
| Balanced | Hard to notice |
| High | Visible on close inspection |
| Extreme | Smallest usable result |
| To a size | Searches for the best quality that fits, with no built-in minimum |

If a target can't be met, the smallest valid file is returned with the reason. Every result is reopened before it counts.

**1 KB is not always possible.** Any picture can reach it as a tiny thumbnail. A short one-page PDF may. A long PDF, a Word file with a lot of text or a video longer than a few seconds usually can't, because the format's own structure is larger than that.

## 8. Methods by format

| Format | Method |
|---|---|
| PDF | Resample pictures, share duplicates, recompress streams, object streams, drop thumbnails and metadata. As a last step for a target, pages become pictures, down to black and white |
| JPG, WebP, HEIC and others | Quality search, then size search. WebP when it keeps clearly more detail |
| PNG | Exact palette when it has 256 colours or fewer, otherwise colour reduction |
| Video | H.264 from the phone's encoder at normal rates, software VP9 at very low rates, fewer frames, smaller picture, less or no sound |
| Audio | FLAC for lossless, AAC at normal rates, Opus below that |
| Word, Excel, PowerPoint | Resample and share pictures, drop the preview thumbnail, best ZIP level |
| JSON, XML, CSS, SVG | Remove spacing |
| Archives | Repack as 7Z |
| Anything else | Packed with GZIP or XZ, and said plainly |

Not planned now: AVIF writing (Android offers no general AVIF encoder), and cutting unused letters out of embedded fonts.

## 9. Liquid Glass

- Sheets, menus and dialogs become real glass, drawn in the same window as the page so that they can bend what is behind them.
- The lens gains edge reflection, inner depth and a light that follows the phone's tilt.
- New controls: transparency, highlight strength, background glow, moving light. Existing ones stay.
- Android 12 gets blur without bending. Older versions and battery saver get solid surfaces.
- Text always sits on enough tint to stay readable.

## 10. Haptics

One class, `Haptics`, with a named pattern for each kind of action, checked against what the motor supports. Every press answers by default, and a control with its own pattern overrides it. Categories: navigation, editing, files, sliders, gestures, results. Repeats are limited, and slider ticks stop in battery saver. Hover feedback works with a mouse or a hovering pen. The S24 FE has no hover sensing for fingers.

## 11. Performance

- The page behind a sheet is recorded only while a sheet is open.
- The tilt sensor runs only while the app is visible, and small movements are ignored.
- Large pictures are filtered in bands, so memory use stays flat.

## 12. Device testing

**There is no Galaxy S24 FE connected to this work, so physical testing can't be done here.** An emulator with the same screen shape stands in. `TESTING_REPORT.md` includes a checklist for the real phone. Haptic feel, smoothness, battery use, 4K export and One UI behaviour stay unverified until it is done.

## 13. Regression testing

All existing tests stay. New tests cover each defect above, each compression level, a 1 KB target for each family and the glass sheets. New sample files add formats that were never tried, such as HEIC, AVIF and PSD.

## 14. Release requirements

1. All unit, engine and screen tests pass. The build now blocks a release if any fail.
2. Full licence texts are in the app.
3. The privacy text matches what the app does.
4. Known limits are listed in the release notes.
5. For a store release only: a private signing key and tests on a real phone.

## 15. Milestones

| # | Milestone | Done when |
|---|---|---|
| M1 | Safety fixes | Tests for defects 1 to 17 pass |
| M2 | Compression | Every family reports honestly, including 1 KB targets |
| M3 | Glass and themes | Screenshots reviewed in light and dark |
| M4 | Haptics | Patterns wired and tested in code |
| M5 | Release gate, notices, documents | A failing test stops the release |
| M6 | 0.10.0 published | All of the above, on the emulator |
| M7 | Real phone | Owner completes the checklist |

## 16. Dependencies and licensing

No new libraries. The unused `haze` entry is removed. Full texts for Apache 2.0, LGPL 3.0, GPL 3.0 and the UnRar licence ship with the app. The owner still has to choose a licence for OmniFile's own code.

## 17. Technical limits

- PDF text edits still use a similar font, not the original.
- Encrypted Word and PowerPoint files are still refused.
- Deleting a file on flash storage doesn't guarantee that its data is overwritten. Android's own storage encryption covers that gap.
- Digital certificate signatures are not supported. The app will warn before breaking one.
- Compression can't beat the information in a file.
