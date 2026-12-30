# Third-party software

The full licence texts ship inside the app: Settings, then Open-source licences. The files are in `app/src/main/assets/licences`.

| Library | Used for | Licence |
|---|---|---|
| FFmpegKit, full build (com.antonkarpenko fork) | Video and sound | LGPL 3.0. Dynamically linked and replaceable. No GPL parts such as x264 are included |
| PdfBox-Android, Bouncy Castle | PDF editing and encryption | Apache 2.0, Bouncy Castle licence |
| Apache POI, Commons Compress | Excel, old Office files, archives | Apache 2.0 |
| Zip4j, zstd-jni, XZ for Java | Archives | Apache 2.0, BSD, 0BSD |
| Junrar | Reading RAR4 | UnRAR licence: may not be used to create a RAR compressor |
| AndroidSVG, ZXing, SnakeYAML Engine | SVG, QR codes, YAML | Apache 2.0 |
| Google ML Kit | Text recognition, document scanner, subject cut-out | Google APIs terms. Recognition runs on the phone. ML Kit may send Google usage and performance figures about itself, not your files |
| AndroidX, Compose, Media3, Room, WorkManager, Hilt, Coil | App framework | Apache 2.0 |
| Instrument Sans, JetBrains Mono | Typefaces | SIL Open Font Licence |

**OmniFile itself has no licence file yet.** Until the owner adds one, others may read the code on GitHub but have no clear right to reuse it. Choosing one is the owner's decision.

Paid libraries are deliberately not included. See `DEVELOPMENT_STATUS.md` for what each would add.
