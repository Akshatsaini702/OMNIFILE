# Security

Version 0.10.0. This lists every finding from the 0.9.0 audit that touches safety or data loss, what was done, and what still stands.

**Read this first:** releases are still signed with a key that is public. Nobody but the owner can fix that. See finding 7.

## Findings

| # | Problem in 0.9.0 | Now | How it was checked |
|---|---|---|---|
| 1 | PDF and ZIP passwords sat as plain text in the app's database | **Fixed.** A job's password is encrypted with a key held by Android Keystore, kept outside backups, and deleted when the job ends. Passwords left by 0.9.0 are erased on first start and the database is rewritten | Screen test `q_passwordsStayPrivate` protects a PDF, then searches all of the app's private storage as root for the password |
| 2 | Redaction could leave form values, bookmarks, details and attachments in the file | **Fixed.** A page with a black box becomes a picture, so nothing lies under the box. Its fields, links, comments and bookmarks go, along with author details, attachments and scripts. The app then reopens the result and refuses it if a covered page still holds text | `l_redactionLeavesNothing` |
| 3 | Rotating, reordering or splitting pages dropped bookmarks and form fields | **Fixed** for rotate, reorder, delete, duplicate, extract and split. Merging keeps them too, and renames fields whose names clash | `l_pagesKeepTheirForm`. Merging was checked once by hand |
| 4 | Editing a protected PDF or workbook saved it without its password | **Fixed.** Both are saved with the same password, using AES-256 for PDFs. A PDF whose owner forbids changes is refused | `l_protectionStays`, `workbookPasswordSurvivesSaving` |
| 5 | Workbooks could be saved with out-of-date totals | **Fixed.** Every formula is recalculated on save. A result the app can't calculate is marked with ≈ and counted in the message, and Excel is asked to recalculate on opening | `storedResultsAreFresh`, `formulasThatCannotBeCalculatedAreMarked` |
| 6 | `12D` or `1E5` in a CSV turned into numbers, wide rows were cut | **Fixed.** Unchanged cells are written back exactly as they were, with the same separator and encoding | `csvKeepsWhatIsNotANumber`, `csvKeepsWideRowsAndEncoding` |
| 7 | The signing key and its password are public | **Open, needs the owner.** The build can hand over to a private key without breaking updates. The owner has to create it: [docs/SIGNING.md](docs/SIGNING.md) | Every build performs the handover with a throwaway key and checks it with `apksigner`. Not tried as an update on a phone |
| 8 | A crafted DOCX or PPTX could get past the size limit | **Fixed.** Bytes are counted while unpacking, not read from the file's own claim. Files with more than 20,000 parts are refused | `officeSizeIsCountedNotTrusted` |
| 9 | Decrypted working copies stayed in the cache | **Fixed.** They are deleted when a job or screen ends, and anything left by a crash is removed at the next start | Code reading. No automatic test |
| 10 | No warning before breaking a digital signature | **Fixed.** The app warns before saving, and again in a job's result | Code reading. No signed sample was tested |
| 11 | A release could go out with failing tests | **Fixed.** The release step runs only after the build, the engine tests and all screen tests pass | This release went through it |

## Standing protections

- The app has no internet permission. Google Play services, a separate app, may download recognition models and send Google usage figures about them.
- No account, no analytics, no API keys.
- Backup is off, so app data doesn't leave through Android's backup.
- Archive entries that point outside the target folder, or unpack to huge sizes are refused (`hostileArchivesAreStopped`).
- XML with a hidden document type is refused, so it can't read other files (`xmlEntityAttacksAreRefused`, `hiddenDocumentTypesAreRefused`).
- Macros, scripts and programs are never run. HTML preview has scripts and network off.
- Originals are replaced only when you choose that. The new file is written beside the original, reopened and checked, then swapped in.
- The app sends no crash reports.

## Known limits

- Deleting a file on flash storage doesn't guarantee its bytes are gone. Android's own encryption covers this when the phone is locked.
- Redaction covers what you mark. Check for the same words elsewhere in the document, and for words inside pictures you didn't cover.
- Large parser libraries (PDFium, FFmpeg, Apache POI, PdfBox) handle untrusted files inside the app's own process. Android's app sandbox is the barrier if one of them has a flaw.
- All-files access is optional, but it is powerful. Without it, use the system file picker.
- No outside security review has been done.
