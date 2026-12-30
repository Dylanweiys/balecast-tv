# BaleCast TV

![BaleCast TV](docs/banner.png)

**English** | [简体中文](README_ZH.md) | [日本語](README_JA.md) | [한국어](README_KO.md) | [Español](README_ES.md)

BaleCast TV (`com.balecast.tv`) is an ad-free LAN link-to-TV streaming player for Android TV. Paste a video page or a direct `.m3u8` / `.mp4` URL on your phone, and the TV extracts the stream and plays it fullscreen.

## Features

- Phone web UI and QR code: open the TV address from any phone on the same LAN, paste a link, and push it to the television.
- Series-level playback history and resume: one history row per series, with episode label and last position.
- Extensible `SiteExtractor` plugin architecture for direct streams, Bilibili, generic CMS players, and custom sites.
- Universal extraction engine: iframe drilling, mainstream web-player configs, DASH `.mpd`, anti-hotlink header passthrough, and conservative M3U8 ad-block filtering.
- Verified real-resolution multi-source switcher that probes playable lines and prefers the sharpest stream.
- Android 7.0+ with TLS 1.3 via Conscrypt, so older TV firmware can still fetch modern HTTPS pages.
- TV and phone UI in English, Simplified Chinese, Japanese, Korean, and Spanish.
- Lightweight release APK, about 5.1 MB, ARM-only (`armeabi-v7a`, `arm64-v8a`).

## Install

1. Download `balecast-tv-v1.3.2.apk` from the release assets, or build it locally.
2. Enable sideloading / unknown sources on the Android TV device.
3. Install with ADB:

```bash
adb connect <TV_IP>:5555
adb install -r balecast-tv-v1.3.2.apk
```

4. Launch **BaleCast TV**. The home screen shows the LAN URL and a QR code.

You can also copy the APK to a USB drive and install it with the TV file manager.

## Quick start

1. Connect the phone and TV to the same Wi-Fi network.
2. Scan the QR code, or open `http://<TV_IP>:8080` in the phone browser.
3. Paste a video page or direct stream URL. An optional title overrides the extracted page title.
4. Tap **Push to TV**. Use the TV remote to pause, seek, switch episodes, or change sources. The phone page can switch sources and episodes while the TV is playing.

TV remote: OK play/pause, Left/Right seek 15 seconds, Up/Down show controls (press Down again to focus Episodes / Sources), Back exits.

iOS Shortcuts can call `http://<TV_IP>:8080/play?url=<encoded-url>&title=<optional-title>`.

## Add a custom SiteExtractor

Playback resolution is a registry of `SiteExtractor` plugins. Built-in order is direct stream, Bilibili, Olevod, then generic CMS HTML. The generic path also drills player iframes, reads common web-player configs, and can play DASH `.mpd` streams.

1. Create a class in `app/src/main/java/com/balecast/tv/extract/`:

```kotlin
class ExampleSiteExtractor : SiteExtractor {
    override val id: String = "example"
    override val claimsExclusively: Boolean = true

    override fun canHandle(url: String): Boolean {
        return url.contains("example.com")
    }

    override fun extract(request: ExtractionRequest): ExtractionResult? {
        val html = when (val fetched = request.fetcher.fetch(request.url)) {
            is FetchResult.Ok -> fetched.body
            else -> return ExtractionResult.Fallback(
                title = null,
                detail = "example page fetch failed"
            )
        }
        val streamUrl = Regex("""https?://[^"' ]+\.m3u8""").find(html)?.value
            ?: return ExtractionResult.Fallback(title = null, detail = "no stream found")
        return ExtractionResult.Playable(
            streamUrl = streamUrl,
            title = null,
            source = id,
            pageUrl = request.url,
            seriesKey = SeriesKeys.infer(request.url)
        )
    }
}
```

2. Register it in `SiteExtractorRegistry.default()` before the generic CMS extractor:

```kotlin
return SiteExtractorRegistry(
    listOf(
        DirectStreamExtractor(),
        BilibiliSiteExtractor(),
        ExampleSiteExtractor(),
        GenericCmsSiteExtractor()
    )
)
```

3. Add a unit test under `app/src/test/java/com/balecast/tv/extract/` and run `./gradlew testDebugUnitTest`.

Return `ExtractionResult.Playable` when a stream URL is ready. Return `ExtractionResult.Fallback` to keep the playlist/title and continue with WebView sniffing.

## Build

Requires JDK 17+ and Android SDK 34.

```bash
./gradlew testDebugUnitTest
./gradlew assembleRelease
```

Release APK: `app/build/outputs/apk/release/app-release.apk`.

`minSdk = 24`, `targetSdk = 34`. The release build uses R8 shrinking and debug signing for sideload installs.

Useful logs:

```bash
adb logcat -s BaleCast
```

## License

MIT. See [LICENSE](LICENSE).
