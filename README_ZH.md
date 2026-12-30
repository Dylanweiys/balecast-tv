# BaleCast TV

![BaleCast TV](docs/banner.png)

[English](README.md) | **简体中文** | [日本語](README_JA.md) | [한국어](README_KO.md) | [Español](README_ES.md)

BaleCast TV（`com.balecast.tv`）是一款面向 Android TV 的局域网无广告视频播放器。在手机上粘贴视频网页或 `.m3u8` / `.mp4` 直链，电视解析出视频流并全屏播放。

## 功能亮点

- 手机网页控制台和二维码：同一局域网内用手机打开电视地址，粘贴链接即可推送到电视。
- 按剧集聚合的播放历史与续播：同一部剧只保留一条记录，并显示看到的集数和进度。
- 可扩展的 `SiteExtractor` 插件架构，内置直链、Bilibili、通用 CMS 解析，也可接入自定义站点。
- 通用解析引擎：自动深入 iframe、识别常见网页播放器配置、支持 DASH `.mpd`、透传防盗链请求头，并保守过滤 M3U8 广告切片。
- 真实分辨率核验的多线路切换：探测可播放线路，并优先选择更清晰的片源。
- 支持 Android 7.0+，通过 Conscrypt 使用 TLS 1.3，方便旧电视固件访问现代 HTTPS 页面。
- 电视和手机界面支持英语、简体中文、日语、韩语和西班牙语。
- 轻量正式版 APK，大约 5.1 MB，仅包含 ARM 架构（`armeabi-v7a`、`arm64-v8a`）。

## 安装

1. 从发布附件下载 `balecast-tv-v1.3.1.apk`，或在本地自行构建。
2. 在 Android TV 上允许安装未知来源应用。
3. 使用 ADB 安装：

```bash
adb connect <电视IP>:5555
adb install -r balecast-tv-v1.3.1.apk
```

4. 打开 **BaleCast TV**。首页会显示局域网地址和二维码。

也可以把 APK 拷到 U 盘，再用电视文件管理器安装。

## 快速上手

1. 手机和电视连接到同一 Wi-Fi。
2. 扫描二维码，或在手机浏览器打开 `http://<电视IP>:8080`。
3. 粘贴视频网页或直链。标题栏可填写自定义标题，填写后会优先于网页提取标题。
4. 点击 **推送播放**。之后可用电视遥控器暂停、快进、选集或切换线路。电视正在播放时，手机页也可切换线路和选集。

电视遥控器：确认键播放/暂停，左右键快退/快进 15 秒，上下键显示控制栏（再按一次下键可聚焦选集/线路），返回键退出播放。

iOS 快捷指令可访问：`http://<电视IP>:8080/play?url=<编码后的链接>&title=<可选标题>`。

## 添加自定义 SiteExtractor

播放解析由 `SiteExtractor` 插件注册表完成。内置顺序为：直链、Bilibili、欧乐、通用 CMS 页面。通用路径还会深入播放器 iframe、读取常见网页播放器配置，并支持 DASH `.mpd`。

1. 在 `app/src/main/java/com/balecast/tv/extract/` 新建解析器：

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

2. 在 `SiteExtractorRegistry.default()` 中、通用 CMS 解析器之前注册：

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

3. 在 `app/src/test/java/com/balecast/tv/extract/` 补充单元测试，并运行 `./gradlew testDebugUnitTest`。

拿到可播放地址时返回 `ExtractionResult.Playable`。若只能拿到标题或选集、仍需 WebView 嗅探，返回 `ExtractionResult.Fallback`。

## 构建

需要 JDK 17+ 和 Android SDK 34。

```bash
./gradlew testDebugUnitTest
./gradlew assembleRelease
```

正式版 APK 路径：`app/build/outputs/apk/release/app-release.apk`。

`minSdk = 24`，`targetSdk = 34`。Release 构建启用 R8 压缩，并使用 debug 签名，便于旁加载安装。

查看日志：

```bash
adb logcat -s BaleCast
```

## 许可证

MIT，见 [LICENSE](LICENSE)。
