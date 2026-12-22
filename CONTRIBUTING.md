# Contributing to FeedVault

Thanks for helping. Bug reports, fixes and new extractors are all welcome.

## Build

You need:

- **JDK 21** (the CI uses Temurin 21).
- **Android SDK** with **NDK 27.0.12077973** and **CMake 3.22.1** (Android Studio → SDK Manager → SDK Tools).
- The **git submodules** (`slimt` and `zstd`, native code for on-device translation):

```bash
git clone --recurse-submodules https://github.com/D4vRAM369/FeedVault.git
# already cloned without them:
git submodule update --init --recursive
```

Then:

```bash
./gradlew :app:assembleFdroidDebug :app:testFdroidDebugUnitTest   # build + unit tests
./gradlew :app:lintFdroidDebug                                    # lint
```

That is what the CI runs on every pull request (for both flavors), so run it before opening one.

### Flavors and Gradle properties

| | |
|---|---|
| `fdroid` | Everything, including video through the embedded yt-dlp. |
| `play` | Everything except YouTube video. |
| `-Pdev` | Installs as a separate app ("FeedVault Dev") so it does not touch your real library. Use it for testing. |
| `-Pabi=arm64-v8a` | Builds only that ABI (smaller APK). |
| `-PselfUpdate=false` | Turns off the built-in updater (the F-Droid build uses this). |
| `-Pcanary` | Runs `ExtractorCanaryTest` against live posts listed in `canary-urls.txt` (copy `canary-urls.example.txt`). |

What each flavor can download lives in one place: `StoreCapabilities` (`app/src/<flavor>/`). Do not add `BuildConfig.FLAVOR` checks inside extractors.

## Adding or fixing an extractor

An extractor turns a post URL into an `ExtractedPost` (text, author, date, media). There is one per network and they do not depend on each other.

1. **Write the extractor** in `app/src/main/kotlin/com/d4vram/feedvault/extract/`, implementing `Extractor` (`Extractor.kt`):
   - `canHandle(url)`: `true` for the URLs of your network.
   - `extract(url)`: fetch and parse. Throw `ExtractionException` for permanent failures (404, unsupported post); let `IOException` through for temporary ones, which are retried.
   - Return `complete = false` if you know something is missing, so the post is saved as partial instead of failing.
2. **Register it** in the `registry` list in `AppContainer.kt`. If the network is new, add it to `Network` (`model/Network.kt`).
3. **Test it with fixtures, never the live network.** Save a trimmed response in `app/src/test/resources/fixtures/<network>/` and serve it with `MockWebServer`; see `BlueskyExtractorTest.kt` for the pattern. Use public posts from your own account or official accounts, and remove anything personal from the fixture.

Rules that keep the app what it is:

- Talk only to the network itself and its media CDNs. **Never send the user's URLs to third-party services** (readers, proxies, scraping APIs).
- **No proprietary dependencies** (Firebase, Google Play Services, Crashlytics, ML Kit): they would break the F-Droid build.
- If extraction fails, the post must still be saved (as failed or partial) with its URL. A post is never lost.

## Pull requests

- One logical change per commit, [Conventional Commits](https://www.conventionalcommits.org/) style in English (`fix(extractor): …`, `feat(marea): …`).
- UI text goes in `strings.xml`, in English (`values/`) and Spanish (`values-es/`).
- Colors, fonts and shapes come from the theme (`ui/theme/`).

## License

By contributing you agree that your contribution is licensed under the [GPL-3.0-or-later](LICENSE).
