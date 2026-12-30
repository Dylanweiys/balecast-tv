# BaleCast TV

![BaleCast TV](docs/banner.png)

[English](README.md) | [简体中文](README_ZH.md) | **日本語** | [한국어](README_KO.md) | [Español](README_ES.md)

BaleCast TV（`com.balecast.tv`）は、Android TV 向けの広告なし LAN 動画プレーヤーです。スマートフォンで動画ページ、または `.m3u8` / `.mp4` の直接リンクを貼り付けると、テレビがストリームを取り出して全画面で再生します。

## 特長

- スマートフォン用ウェブ画面と QR コード：同じ LAN 上のスマートフォンからテレビのアドレスを開き、リンクを貼り付けてテレビへ送れます。
- シリーズ単位の再生履歴と続きから再生：同じ作品は履歴に 1 行だけ残り、話数と前回位置を表示します。
- 拡張可能な `SiteExtractor` プラグイン構成。直接ストリーム、Bilibili、汎用 CMS プレーヤー、独自サイトに対応できます。
- 汎用抽出エンジン：iframe の自動追跡、主要なウェブプレーヤー設定、DASH `.mpd`、ホットリンク防止ヘッダーの引き継ぎ、控えめな M3U8 広告ブロック除去に対応します。
- 実解像度を確認する複数ソース切り替え。再生可能な回線を調べ、より鮮明なストリームを優先します。
- Android 7.0 以降に対応し、Conscrypt 経由で TLS 1.3 を使います。古いテレビのファームウェアでも現代的な HTTPS ページを取得できます。
- テレビとスマートフォンの画面は、英語、簡体字中国語、日本語、韓国語、スペイン語に対応しています。
- 軽量なリリース APK。約 5.1 MB で、ARM のみ（`armeabi-v7a`、`arm64-v8a`）です。

## インストール

1. リリース資産から `balecast-tv-v1.3.0.apk` をダウンロードするか、ローカルでビルドします。
2. Android TV で提供元不明アプリのインストールを許可します。
3. ADB でインストールします。

```bash
adb connect <TV_IP>:5555
adb install -r balecast-tv-v1.3.0.apk
```

4. **BaleCast TV** を起動します。ホーム画面に LAN の URL と QR コードが表示されます。

APK を USB メモリにコピーし、テレビのファイルマネージャーからインストールすることもできます。

## 使い方

1. スマートフォンとテレビを同じ Wi-Fi に接続します。
2. QR コードを読み取るか、スマートフォンのブラウザで `http://<TV_IP>:8080` を開きます。
3. 動画ページまたは直接ストリームの URL を貼り付けます。任意のタイトルを入れると、ページから抽出したタイトルより優先されます。
4. **テレビへ送る** をタップします。テレビのリモコンで一時停止、シーク、話数の切り替え、ソースの変更ができます。再生中でも、スマートフォン画面からソースと話数を切り替えられます。

テレビのリモコン：決定キーで再生/一時停止、左右キーで 15 秒シーク、上下キーで操作バーを表示（もう一度下キーを押すとエピソード / ソースにフォーカス）、戻るキーで再生を終了します。

iOS のショートカットからは `http://<TV_IP>:8080/play?url=<encoded-url>&title=<optional-title>` を呼び出せます。

## 独自の SiteExtractor を追加する

再生の解決は `SiteExtractor` プラグインの登録順で行います。組み込みの順序は、直接ストリーム、Bilibili、Olevod、汎用 CMS HTML です。汎用経路ではプレーヤー iframe の追跡、一般的なウェブプレーヤー設定の読み取り、DASH `.mpd` 再生にも対応します。

1. `app/src/main/java/com/balecast/tv/extract/` にクラスを作成します。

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

2. `SiteExtractorRegistry.default()` で、汎用 CMS 抽出器より前に登録します。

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

3. `app/src/test/java/com/balecast/tv/extract/` に単体テストを追加し、`./gradlew testDebugUnitTest` を実行します。

ストリーム URL が用意できたら `ExtractionResult.Playable` を返します。プレイリストやタイトルだけが分かり、WebView での検出を続ける場合は `ExtractionResult.Fallback` を返します。

## ビルド

JDK 17 以降と Android SDK 34 が必要です。

```bash
./gradlew testDebugUnitTest
./gradlew assembleRelease
```

リリース APK：`app/build/outputs/apk/release/app-release.apk`。

`minSdk = 24`、`targetSdk = 34` です。リリースビルドは R8 による縮小を行い、サイドロード用に debug 署名を使います。

ログの確認：

```bash
adb logcat -s BaleCast
```

## ライセンス

MIT。詳細は [LICENSE](LICENSE) を参照してください。
