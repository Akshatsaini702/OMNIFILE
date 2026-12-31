**Galaxy S24 FE and nearly every phone made since 2017: download the `arm64-v8a` APK.** `armeabi-v7a` is for older 32-bit phones, `x86_64` for emulators. Needs Android 10 or later. It installs over earlier versions and keeps your settings.

## New in 0.11.0

**Name every file yourself.** Saving a copy, exporting and "Save as PDF" now ask what to call the file, with a name already filled in. Every tool has a File name box too. The ending is added for you, several files are numbered, and nothing is ever overwritten: if the name is taken, "(2)" is added.

## Fixed in 0.10.1

Repairing a badly damaged PDF now tells the truth. It names the pages that came back blank or incomplete, and refuses a file whose pages are all empty. Before, it said every page opened.

## New in 0.10.0

- **Compression to a size.** Choose Lossless, Balanced, High, Extreme or type a size, down to 1 KB. You see the size before and after, whether the target was met and what was lost. If a file can't get that small, you get the smallest version that still opens and the reason.
- **Liquid glass, rebuilt.** Glass now bends and mirrors what lies under it, and the light moves as you tilt the phone. Sheets and dialogs are glass too. New sliders for blur, transparency, highlights and background glow, plus Crystal and Tinted looks. All 20 themes are still there.
- **Haptics everywhere**, with a switch for each kind and three strengths.
- **Safer files.** Protected PDFs and workbooks keep their password when you edit them. Redaction removes fields, bookmarks and details as well. Totals in workbooks are recalculated when you save. Page changes keep bookmarks and form fields. Photos export at full size.
- **More private.** The app no longer has internet permission, and passwords are never stored as plain text.
- Tested for the first time: HEIC, AVIF, JPEG 2000, ICO, PSD, ISO, 7Z, MOV, MPG, TS, 3GP, AIFF, AAC, and Word and PowerPoint files with macros.

## Fixed from 0.9.0

- WebM videos made by 0.9.0 may not play. If you made any that matter, make them again from the original.
- On a slow start, a file opened from another app could be dropped.

## Good to know

- Tested on an Android 14 emulator, **not on a physical phone**. How the vibration feels, battery use, and smoothness with full glass are unproven.
- The signing key of these builds is public. That is fine for trying the app, not for sharing it widely. The owner can fix it with [docs/SIGNING.md](https://github.com/Akshatsaini702/OMNIFILE/blob/main/docs/SIGNING.md).
- Play Protect may warn that it doesn't recognise the developer.

Details: [status](https://github.com/Akshatsaini702/OMNIFILE/blob/main/DEVELOPMENT_STATUS.md), [test report](https://github.com/Akshatsaini702/OMNIFILE/blob/main/TESTING_REPORT.md), [security](https://github.com/Akshatsaini702/OMNIFILE/blob/main/SECURITY_AUDIT.md), [formats](https://github.com/Akshatsaini702/OMNIFILE/blob/main/FORMAT_SUPPORT_MATRIX.md).
