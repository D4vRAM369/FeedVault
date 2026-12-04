<p align="center">
  <img src="fastlane/metadata/android/en-US/images/icon.png" width="112" alt="FeedVault icon">
</p>

<h1 align="center">FeedVault</h1>

<p align="center">
  Your posts, saved offline. No account, no server, no tracking.
</p>

<p align="center">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0--or--later-blue" alt="License: GPL-3.0-or-later"></a>
  <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?logo=android&logoColor=white" alt="Android 8.0+ (API 26)">
</p>

<p align="center">
  <b>English</b> · <a href="README.es.md">Español</a>
</p>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="fastlane/metadata/android/en-US/images/phoneScreenshots/7_library_dark.png">
    <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1_library.png" width="260" alt="Library: a grid of saved posts with colour categories">
  </picture>
</p>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="fastlane/metadata/android/en-US/images/phoneScreenshots/8_reader_dark.png">
    <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2_reader.png" width="200" alt="Reader: a saved post with its image, opened offline">
  </picture>
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="fastlane/metadata/android/en-US/images/phoneScreenshots/3_search_dark.png">
    <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3_search.png" width="200" alt="Search: offline full-text results with highlighted matches">
  </picture>
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="fastlane/metadata/android/en-US/images/phoneScreenshots/9_marea_dark.png">
    <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4_marea.png" width="200" alt="Marea: a post saved one year ago today comes back">
  </picture>
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="fastlane/metadata/android/en-US/images/phoneScreenshots/6_onboarding_dark.png">
    <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/6_onboarding.png" width="200" alt="Intro: share any post to FeedVault from the share sheet">
  </picture>
</p>

> **Status:** early development. There is no public release yet, and only X, Reddit, Bluesky, Mastodon and Threads have dedicated extractors so far. Other sites get a basic copy (see [Supported networks](#supported-networks)).

## Contents

- [Why](#why)
- [Features](#features)
- [Privacy](#privacy)
- [Supported networks](#supported-networks)
- [Install](#install)
- [Quick start](#quick-start)
- [Build](#build)
- [Backup and restore](#backup-and-restore)
- [How it works](#how-it-works)
- [Roadmap](#roadmap)
- [Contributing](#contributing)
- [Credits](#credits)
- [Support](#support)
- [License](#license)

## Why

You find interesting stuff on social media, but it gets lost in the endless scroll—or buried in Like/Saved lists across every platform. FeedVault solves that: it gathers the posts you care about from every platform you use. Posts disappear—accounts get deleted, links rot, platforms lock content behind logins. FeedVault keeps your own copy on your phone: no account, no trackers, fully self-hosted.

## Features

- **Save from the share sheet.** One tap from X, Reddit, a browser or any app that shares a link.
- **Full offline copy.** Text, images and video are stored on the phone and open in airplane mode.
- **Nothing gets lost.** If a page can't be read, the post is still saved with its link, marked partial or failed, and you can retry.
- **Organise.** Categories with colour and icon, tags, favourites, notes.
- **Search.** Full-text search over everything you saved, on the device.
- **Marea** ("tide" in Spanish). Each day a few older saves come back, oldest and never-reopened first, plus anniversaries.
- **Backup.** Export and import the whole archive as one `.zip`.
- **Comfortable.** Light and dark themes, dynamic colour on Android 12+, English and Spanish (per-app language on Android 13+), TalkBack labels.

## Privacy

- No account, no analytics, no ads, no crash reporting.
- FeedVault only connects to the site you shared from and its media servers. Your links are never sent to third-party services, proxies or "reader" APIs.
- Everything stays on the phone. Backups are files you export and keep yourself.
- No proprietary libraries: no Firebase, no Google Play Services.

Permissions in the APK:

| Permission | Why |
|---|---|
| `INTERNET` | Download the post you shared. |
| `ACCESS_NETWORK_STATE`, `WAKE_LOCK`, `FOREGROUND_SERVICE`, `RECEIVE_BOOT_COMPLETED` | Added by WorkManager to finish downloads in the background. |

## Supported networks

| Network | Text | Images | Video | Notes |
|---|:-:|:-:|:-:|---|
| X / Twitter | ✓ | ✓ | ✓ | Dedicated extractor. |
| Reddit | ✓ | ✓ | ✓ | Reddit blocks anonymous apps, so FeedVault opens the post in a visible page and saves it once it loads. If that fails, you can paste the text. |
| Bluesky | ✓ | ✓ | ✓ | Public API, no account. Saves the author's own thread and quoted posts. |
| Mastodon | ✓ | ✓ | ✓ | Any instance, through its public API. Saves the author's own thread, content warnings and quoted posts. |
| Instagram | ✓ | ✓ | ✓ | Posts, carousels and Reels from the public embed page, no account. Stories need a login, so share the story file to FeedVault instead (see Tips in Settings). |
| Threads | ✓ | — | — | Text, author and date from the public embed page. Images and video are not saved yet, so the post is marked partial. |
| Any other site | ✓ | Preview | — | Title, description and preview image from the page metadata. Pages behind a login are saved as partial, with the link. |

Threads, Mastodon, Bluesky, Pinterest, Instagram and YouTube are planned. FeedVault does not bypass logins, paywalls or bot protection.

## Install

- **[F-Droid](https://f-droid.org/):** coming with the first release.
- **APK:** will be attached to [GitHub Releases](https://github.com/D4vRAM369/FeedVault/releases) once there is a release.

To check that an APK is really from this project, compare its signing certificate:

```bash
apksigner verify --print-certs FeedVault.apk | grep SHA-256
```

Expected SHA-256: `f4a2e5aed4e1a14740262273437111102b1fafee257343baa2ad863a6df2b5d2`

## Quick start

1. Open a post in any app (X, Reddit, a browser…).
2. Tap **Share** and choose **FeedVault**.
3. The post is saved in the background. Open FeedVault to read it, even offline.

## Build

Requirements: JDK 17 (the Kotlin toolchain the build uses) and the Android SDK (compileSdk 37).

```bash
git clone https://github.com/D4vRAM369/FeedVault.git
cd FeedVault
./gradlew :app:assembleFdroidDebug :app:testFdroidDebugUnitTest
```

The APK is in `app/build/outputs/apk/fdroid/debug/`.

| Flavor | What it is |
|---|---|
| `fdroid` | Full build. |
| `play` | Same app without YouTube video download and without the donation link, to follow Google Play policy. |

- `-Pdev` builds "FeedVault Dev" (`io.github.d4vram369.feedvault.dev`). It installs next to the regular app, so tests never touch your real archive.
- Release builds are signed only if a `keystore.properties` file exists in the project root (ignored by git). Without it the release APK is unsigned, as F-Droid expects.

## Backup and restore

**Settings → Export backup** writes a `.zip` with the database and all media. **Settings → Import backup** checks the file (format, version, integrity) before replacing anything, then restarts the app with the restored archive.

## How it works

1. Sharing a link opens a small transparent screen that stores the post as *pending* and closes.
2. A [WorkManager](https://developer.android.com/topic/libraries/architecture/workmanager) job picks the extractor for the site, or the generic one as a fallback.
3. Text goes to a [Room](https://developer.android.com/training/data-storage/room) database with a full-text index. Media files go to the app's private storage.
4. The post ends as OK, partial or failed. It is never dropped.
5. The UI is [Jetpack Compose](https://developer.android.com/compose) with Material 3. Fonts are bundled, and there are no network calls besides the download.

## Roadmap

- More extractors: Threads, Mastodon, Bluesky, Pinterest, Instagram, YouTube.
- Archive posts, optional daily Marea reminder.
- First release on F-Droid, then Google Play.

## Contributing

Issues and ideas are welcome. For code, please open an issue first so we can agree on the approach.

- Commits follow [Conventional Commits](https://www.conventionalcommits.org/) (`feat(extractor): …`, `fix(marea): …`).
- Extractor tests use small saved fixtures, never live network calls.
- Every UI string goes in `strings.xml` in English and Spanish. Lint fails on missing translations.
- Before a pull request, run the tests and lint for both flavors:

```bash
./gradlew :app:testFdroidDebugUnitTest :app:testPlayDebugUnitTest :app:lintFdroidDebug :app:lintPlayDebug
```

## Credits

- **D4vRAM369**: author and maintainer.
- Design created with Claude Design.
- Built with help from Claude Code.
- Screenshots show public posts from the Kotlin, Android Developers and F-Droid blogs.

## Support

If FeedVault is useful to you, you can [buy me a coffee](https://www.buymeacoffee.com/D4vRAM369). Thank you!

## License

[GPL-3.0-or-later](LICENSE) © D4vRAM369. Bundled fonts are under the SIL Open Font License 1.1. Third-party libraries are listed in the app under *About & licenses*.
