# BaleCast TV

![BaleCast TV](docs/banner.png)

[English](README.md) | [简体中文](README_ZH.md) | [日本語](README_JA.md) | [한국어](README_KO.md) | **Español**

BaleCast TV (`com.balecast.tv`) es un reproductor de vídeo por LAN sin anuncios para Android TV. Pega en el teléfono una página de vídeo o un enlace directo `.m3u8` / `.mp4`, y el televisor extrae el flujo y lo reproduce a pantalla completa.

## Funciones

- Interfaz web del teléfono y código QR: abre la dirección del televisor desde cualquier teléfono en la misma LAN, pega un enlace y envíalo al televisor.
- Historial y reanudación por serie: una sola fila por serie, con la etiqueta del episodio y la última posición.
- Arquitectura extensible de complementos `SiteExtractor` para flujos directos, Bilibili, reproductores CMS genéricos y sitios personalizados.
- Motor de extracción universal: perforación de iframes, configuraciones habituales de reproductores web, DASH `.mpd`, reenvío de cabeceras anti-hotlink y filtrado conservador de bloques publicitarios M3U8.
- Selector de varias fuentes con resolución real verificada: prueba las líneas reproducibles y prefiere el flujo más nítido.
- Android 7.0+ con TLS 1.3 mediante Conscrypt, para que el firmware antiguo del televisor pueda seguir obteniendo páginas HTTPS modernas.
- Interfaz del televisor y del teléfono en inglés, chino simplificado, japonés, coreano y español.
- APK de lanzamiento ligero, de unos 5.1 MB, solo ARM (`armeabi-v7a`, `arm64-v8a`).

## Instalación

1. Descarga `balecast-tv-v1.2.0.apk` de los archivos de la versión, o compílalo en local.
2. Activa la instalación de orígenes desconocidos en el dispositivo Android TV.
3. Instálalo con ADB:

```bash
adb connect <TV_IP>:5555
adb install -r balecast-tv-v1.2.0.apk
```

4. Abre **BaleCast TV**. La pantalla de inicio muestra la URL de la LAN y un código QR.

También puedes copiar el APK a una memoria USB e instalarlo con el administrador de archivos del televisor.

## Inicio rápido

1. Conecta el teléfono y el televisor a la misma red Wi-Fi.
2. Escanea el código QR, o abre `http://<TV_IP>:8080` en el navegador del teléfono.
3. Pega una página de vídeo o una URL de flujo directo. Un título opcional sustituye al título extraído de la página.
4. Pulsa **Enviar al TV**. Usa el mando del televisor para pausar, avanzar o retroceder, cambiar de episodio o cambiar de fuente. La página del teléfono puede cambiar fuentes y episodios mientras el televisor reproduce.

Mando del televisor: OK reproduce o pausa, Izquierda/Derecha avanzan o retroceden 15 segundos, Arriba/Abajo muestran los controles (pulsa Abajo otra vez para enfocar Episodios / Fuentes), Atrás sale de la reproducción.

Los atajos de iOS pueden llamar a `http://<TV_IP>:8080/play?url=<encoded-url>&title=<optional-title>`.

## Añadir un SiteExtractor personalizado

La resolución de reproducción es un registro de complementos `SiteExtractor`. El orden integrado es flujo directo, Bilibili, Olevod y después HTML CMS genérico. La ruta genérica también recorre iframes del reproductor, lee configuraciones habituales y puede reproducir DASH `.mpd`.

1. Crea una clase en `app/src/main/java/com/balecast/tv/extract/`:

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

2. Regístralo en `SiteExtractorRegistry.default()` antes del extractor CMS genérico:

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

3. Añade una prueba unitaria en `app/src/test/java/com/balecast/tv/extract/` y ejecuta `./gradlew testDebugUnitTest`.

Devuelve `ExtractionResult.Playable` cuando la URL del flujo esté lista. Devuelve `ExtractionResult.Fallback` para conservar la lista de episodios y el título, y continuar con la detección mediante WebView.

## Compilación

Requiere JDK 17+ y Android SDK 34.

```bash
./gradlew testDebugUnitTest
./gradlew assembleRelease
```

APK de lanzamiento: `app/build/outputs/apk/release/app-release.apk`.

`minSdk = 24`, `targetSdk = 34`. La compilación de lanzamiento usa reducción R8 y firma de depuración para instalaciones laterales.

Registros útiles:

```bash
adb logcat -s BaleCast
```

## Licencia

MIT. Consulta [LICENSE](LICENSE).
