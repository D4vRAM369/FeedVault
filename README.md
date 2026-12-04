# FeedVault

Personal offline archive for posts you share from social networks. Android · Kotlin · Jetpack Compose · GPL-3.0.

Share a post to FeedVault and it keeps a full local copy: text, images and video. Sort it with colour categories, tags and favourites, find it again with full-text search, and rediscover old saves in **Marea** (Spanish for "tide"), a small daily selection from your archive.

> Status: early development. There is no public release yet.

## Privacy

- No account, no server, no analytics, no tracking.
- FeedVault only talks to the network you shared from and its media CDN. Your links are never sent to third-party services or proxies.
- Everything lives on your phone. Backups are a `.zip` you export and import yourself.
- No proprietary dependencies (no Firebase, no Google Play Services).

## Features

- Save from the Android share sheet. If extraction fails, the post is still kept with its link.
- Dedicated extractors (X, Reddit) plus a generic one for any page with Open Graph metadata.
- Offline reader for text, images and video.
- Categories with colour and icon, tags, favourites.
- Full-text search.
- Light and dark themes, dynamic colour, English and Spanish.
- Backup and restore of the whole archive.

## Build

Requirements: JDK 21 and the Android SDK (compileSdk 37, minSdk 26).

```bash
./gradlew :app:assembleFdroidDebug :app:testFdroidDebugUnitTest
```

Flavors:

| Flavor | What it is |
|---|---|
| `fdroid` | Full build. |
| `play` | Same app without YouTube video download and without the donation link, to follow Google Play policy. |

`-Pdev` builds a separate "FeedVault Dev" app (`io.github.d4vram369.feedvault.dev`) that installs next to the regular one.

Release builds are signed only if a `keystore.properties` file exists in the project root (it is ignored by git). Without it the release APK is unsigned, as F-Droid expects.

## License

FeedVault is free software under the [GNU General Public License v3.0 or later](LICENSE). Bundled fonts are under the SIL Open Font License 1.1; libraries are listed in the app under *About & licenses*.

## Credits

- **D4vRAM369**: author and maintainer.
- Design created with Claude Design.
- Built with help from Claude Code.

If FeedVault is useful to you, you can [buy me a coffee](https://www.buymeacoffee.com/D4vRAM369).
