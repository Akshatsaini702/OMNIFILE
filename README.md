# OmniFile

View, edit, convert and compress files on an Android phone. Everything runs on the phone; OmniFile has no server and no account.

**Download:** [latest release](https://github.com/Akshatsaini702/OMNIFILE/releases/latest). Pick `arm64-v8a` for a Galaxy S24 FE and nearly every phone made since 2017. Needs Android 10 or later.

- What works and what doesn't: [DEVELOPMENT_STATUS.md](DEVELOPMENT_STATUS.md)
- What was tested, and a phone checklist: [TESTING_REPORT.md](TESTING_REPORT.md)
- Security: [SECURITY_AUDIT.md](SECURITY_AUDIT.md)
- Every format and how far support goes: [FORMAT_SUPPORT_MATRIX.md](FORMAT_SUPPORT_MATRIX.md)
- Design system: [docs/DESIGN_SYSTEM.md](docs/DESIGN_SYSTEM.md)
- Libraries and licences: [docs/THIRD_PARTY.md](docs/THIRD_PARTY.md)

## Layout

| Path | What it holds |
|---|---|
| `engine/` | Formats, detection, conversion graph, and the PDF, Office, picture, media and archive work. No UI |
| `app/` | Compose UI, repositories, background work |
| `uitest/` | Drives the installed release app from outside |
| `scripts/` | What CI runs on the emulator |

A new format is one line in `engine/.../Format.kt`. A new conversion is an `Edge` declared by a `ConverterAdapter`; the graph finds routes through it, and the app offers them.

## Build

    ./gradlew :app:assembleRelease                 # APKs in app/build/outputs/apk/release
    ./gradlew :engine:testDebugUnitTest            # JVM tests
    ./gradlew :engine:connectedDebugAndroidTest    # engine on a device, with real files

JDK 17 and Android SDK 35. The signing key in `keystore/` is public and only for sideloading. [docs/SIGNING.md](docs/SIGNING.md) explains how to move to a private one without breaking updates.
