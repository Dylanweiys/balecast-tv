# BaleCast TV

![BaleCast TV](docs/banner.png)

[English](README.md) | [简体中文](README_ZH.md) | [日本語](README_JA.md) | **한국어** | [Español](README_ES.md)

BaleCast TV(`com.balecast.tv`)는 Android TV용 광고 없는 LAN 동영상 플레이어입니다. 휴대폰에서 동영상 페이지나 `.m3u8` / `.mp4` 직접 링크를 붙여 넣으면, TV가 스트림을 추출해 전체 화면으로 재생합니다.

## 주요 기능

- 휴대폰 웹 UI와 QR 코드: 같은 LAN에 있는 휴대폰에서 TV 주소를 열고, 링크를 붙여 넣어 TV로 보낼 수 있습니다.
- 시리즈 단위 재생 기록과 이어보기: 같은 작품은 기록에 한 줄만 남고, 회차와 마지막 위치를 보여 줍니다.
- 확장 가능한 `SiteExtractor` 플러그인 구조로 직접 스트림, Bilibili, 일반 CMS 플레이어, 사용자 지정 사이트를 지원합니다.
- 범용 추출 엔진: iframe 자동 추적, 주요 웹 플레이어 설정, DASH `.mpd`, 핫링크 방지 헤더 전달, 보수적인 M3U8 광고 구간 제거를 지원합니다.
- 실제 해상도를 확인하는 다중 소스 전환: 재생 가능한 회선을 검사하고 더 선명한 스트림을 우선합니다.
- Android 7.0 이상을 지원하며 Conscrypt로 TLS 1.3을 사용합니다. 오래된 TV 펌웨어에서도 최신 HTTPS 페이지를 가져올 수 있습니다.
- TV와 휴대폰 UI는 영어, 중국어 간체, 일본어, 한국어, 스페인어를 지원합니다.
- 가벼운 릴리스 APK, 약 5.1 MB, ARM 전용(`armeabi-v7a`, `arm64-v8a`).

## 설치

1. 릴리스 첨부 파일에서 `balecast-tv-v1.2.0.apk`를 받거나 로컬에서 빌드합니다.
2. Android TV에서 알 수 없는 출처 앱 설치를 허용합니다.
3. ADB로 설치합니다.

```bash
adb connect <TV_IP>:5555
adb install -r balecast-tv-v1.2.0.apk
```

4. **BaleCast TV**를 실행합니다. 홈 화면에 LAN 주소와 QR 코드가 표시됩니다.

APK를 USB에 복사한 뒤 TV 파일 관리자로 설치할 수도 있습니다.

## 빠른 시작

1. 휴대폰과 TV를 같은 Wi-Fi에 연결합니다.
2. QR 코드를 스캔하거나 휴대폰 브라우저에서 `http://<TV_IP>:8080`을 엽니다.
3. 동영상 페이지 또는 직접 스트림 URL을 붙여 넣습니다. 선택 제목을 입력하면 페이지에서 추출한 제목보다 우선합니다.
4. **TV로 보내기**를 누릅니다. TV 리모컨으로 일시정지, 탐색, 회차 전환, 소스 변경을 할 수 있습니다. 재생 중에도 휴대폰 화면에서 소스와 회차를 바꿀 수 있습니다.

TV 리모컨: 확인 키로 재생/일시정지, 왼쪽/오른쪽 키로 15초 탐색, 위/아래 키로 컨트롤 표시(아래 키를 한 번 더 누르면 에피소드 / 소스에 포커스), 뒤로 키로 재생 종료.

iOS 단축어는 `http://<TV_IP>:8080/play?url=<encoded-url>&title=<optional-title>`을 호출할 수 있습니다.

## 사용자 지정 SiteExtractor 추가

재생 해석은 `SiteExtractor` 플러그인 등록 순서로 진행됩니다. 기본 순서는 직접 스트림, Bilibili, Olevod, 일반 CMS HTML입니다. 일반 경로는 플레이어 iframe 추적, 주요 웹 플레이어 설정 해석, DASH `.mpd` 재생도 지원합니다.

1. `app/src/main/java/com/balecast/tv/extract/`에 클래스를 만듭니다.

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

2. `SiteExtractorRegistry.default()`에서 일반 CMS 추출기보다 앞에 등록합니다.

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

3. `app/src/test/java/com/balecast/tv/extract/`에 단위 테스트를 추가하고 `./gradlew testDebugUnitTest`를 실행합니다.

스트림 URL이 준비되면 `ExtractionResult.Playable`을 반환합니다. 재생목록이나 제목만 있고 WebView 탐색을 이어가야 하면 `ExtractionResult.Fallback`을 반환합니다.

## 빌드

JDK 17 이상과 Android SDK 34가 필요합니다.

```bash
./gradlew testDebugUnitTest
./gradlew assembleRelease
```

릴리스 APK: `app/build/outputs/apk/release/app-release.apk`.

`minSdk = 24`, `targetSdk = 34`. 릴리스 빌드는 R8 축소를 사용하고, 사이드로드 설치를 위해 debug 서명을 사용합니다.

로그 확인:

```bash
adb logcat -s BaleCast
```

## 라이선스

MIT. [LICENSE](LICENSE)를 참고하세요.
