package com.balecast.tv.server

enum class SupportedLanguage(
    val code: String,
    val nativeName: String,
    val htmlLang: String
) {
    EN("en", "English", "en"),
    ZH("zh", "中文", "zh-CN"),
    JA("ja", "日本語", "ja"),
    KO("ko", "한국어", "ko"),
    ES("es", "Español", "es");

    companion object {
        val registry: List<SupportedLanguage> = entries

        fun fromCode(raw: String?): SupportedLanguage? {
            val value = raw?.trim()?.lowercase().orEmpty()
            if (value.isEmpty()) return null
            registry.firstOrNull { it.code == value || it.htmlLang.equals(value, true) }?.let { return it }
            val prefix = value.substringBefore('-').substringBefore('_')
            return when (prefix) {
                "zh" -> ZH
                "ja" -> JA
                "ko" -> KO
                "es" -> ES
                "en" -> EN
                else -> registry.firstOrNull { it.code == prefix }
            }
        }
    }
}

object WebI18n {
    const val STORAGE_KEY = "balecast.lang"

    private val english: Map<String, String> = linkedMapOf(
        "appName" to "BaleCast TV",
        "pastePlaceholder" to "Paste a video link",
        "titleOptional" to "Title (optional)",
        "pushPlay" to "Push to TV",
        "recent" to "Recently played",
        "emptyHistory" to "No playback history",
        "playing" to "Playing",
        "paused" to "Paused",
        "sources" to "Sources",
        "episodes" to "Episodes",
        "paste" to "Paste",
        "finished" to "Finished",
        "untitled" to "Untitled",
        "language" to "Language",
        "sourcePrefix" to "Source",
        "playable" to "Playable",
        "unavailable" to "Unavailable",
        "errorPasteFirst" to "Paste a link first",
        "errorHttpOnly" to "Only http/https links are supported",
        "errorPushFailed" to "Could not send to the TV, please retry",
        "errorBusy" to "TV is busy, please try again later",
        "errorMissingUrl" to "Missing url",
        "errorUnknownControl" to "Unknown control action",
        "errorNoPlayback" to "Nothing is playing",
        "playAccepted" to "Sent to TV",
        "backToControl" to "Back to remote",
        "missingLink" to "Missing link",
        "invalidLink" to "Invalid link",
        "resolving" to "Starting playback",
        "delete" to "Delete"
    )

    private val dictionaries: Map<SupportedLanguage, Map<String, String>> = mapOf(
        SupportedLanguage.EN to english,
        SupportedLanguage.ZH to english + mapOf(
            "pastePlaceholder" to "粘贴视频链接",
            "titleOptional" to "标题（可选）",
            "pushPlay" to "推送播放",
            "recent" to "最近播放",
            "emptyHistory" to "暂无播放记录",
            "playing" to "播放中",
            "paused" to "已暂停",
            "sources" to "线路",
            "episodes" to "选集",
            "paste" to "粘贴",
            "finished" to "已看完",
            "untitled" to "未命名",
            "language" to "语言",
            "sourcePrefix" to "线路",
            "playable" to "可播放",
            "unavailable" to "不可用",
            "errorPasteFirst" to "请先粘贴链接",
            "errorHttpOnly" to "仅支持 http/https 链接",
            "errorPushFailed" to "无法推送到电视，请重试",
            "errorBusy" to "电视正忙，请稍后重试",
            "errorMissingUrl" to "缺少链接",
            "errorUnknownControl" to "未知控制指令",
            "errorNoPlayback" to "当前没有可控制的播放",
            "playAccepted" to "已推送到电视",
            "backToControl" to "返回控制页",
            "missingLink" to "缺少链接",
            "invalidLink" to "链接无效",
            "resolving" to "正在开始播放",
            "delete" to "删除"
        ),
        SupportedLanguage.JA to english + mapOf(
            "pastePlaceholder" to "動画リンクを貼り付け",
            "titleOptional" to "タイトル（任意）",
            "pushPlay" to "テレビで再生",
            "recent" to "最近の再生",
            "emptyHistory" to "再生履歴はありません",
            "playing" to "再生中",
            "paused" to "一時停止",
            "sources" to "ソース",
            "episodes" to "エピソード",
            "paste" to "貼り付け",
            "finished" to "視聴済み",
            "untitled" to "無題",
            "language" to "言語",
            "sourcePrefix" to "ソース",
            "playable" to "再生可能",
            "unavailable" to "利用不可",
            "errorPasteFirst" to "先にリンクを貼り付けてください",
            "errorHttpOnly" to "http/https リンクのみ対応しています",
            "errorPushFailed" to "テレビに送信できませんでした。再試行してください",
            "errorBusy" to "テレビが処理中です。しばらくしてから再試行してください",
            "errorMissingUrl" to "URL がありません",
            "errorUnknownControl" to "不明な操作です",
            "errorNoPlayback" to "操作できる再生がありません",
            "playAccepted" to "テレビに送信しました",
            "backToControl" to "リモコンに戻る",
            "missingLink" to "リンクがありません",
            "invalidLink" to "無効なリンク",
            "resolving" to "再生を開始しています",
            "delete" to "削除"
        ),
        SupportedLanguage.KO to english + mapOf(
            "pastePlaceholder" to "동영상 링크 붙여넣기",
            "titleOptional" to "제목(선택)",
            "pushPlay" to "TV로 보내기",
            "recent" to "최근 재생",
            "emptyHistory" to "재생 기록이 없습니다",
            "playing" to "재생 중",
            "paused" to "일시정지",
            "sources" to "소스",
            "episodes" to "에피소드",
            "paste" to "붙여넣기",
            "finished" to "시청 완료",
            "untitled" to "제목 없음",
            "language" to "언어",
            "sourcePrefix" to "소스",
            "playable" to "재생 가능",
            "unavailable" to "사용할 수 없음",
            "errorPasteFirst" to "먼저 링크를 붙여넣으세요",
            "errorHttpOnly" to "http/https 링크만 지원합니다",
            "errorPushFailed" to "TV로 보내지 못했습니다. 다시 시도하세요",
            "errorBusy" to "TV가 사용 중입니다. 잠시 후 다시 시도하세요",
            "errorMissingUrl" to "URL이 없습니다",
            "errorUnknownControl" to "알 수 없는 제어 명령입니다",
            "errorNoPlayback" to "제어할 재생이 없습니다",
            "playAccepted" to "TV로 보냈습니다",
            "backToControl" to "리모컨으로 돌아가기",
            "missingLink" to "링크가 없습니다",
            "invalidLink" to "잘못된 링크",
            "resolving" to "재생을 시작합니다",
            "delete" to "삭제"
        ),
        SupportedLanguage.ES to english + mapOf(
            "pastePlaceholder" to "Pega un enlace de vídeo",
            "titleOptional" to "Título (opcional)",
            "pushPlay" to "Enviar al TV",
            "recent" to "Reproducido recientemente",
            "emptyHistory" to "No hay historial de reproducción",
            "playing" to "Reproduciendo",
            "paused" to "En pausa",
            "sources" to "Fuentes",
            "episodes" to "Episodios",
            "paste" to "Pegar",
            "finished" to "Terminado",
            "untitled" to "Sin título",
            "language" to "Idioma",
            "sourcePrefix" to "Fuente",
            "playable" to "Reproducible",
            "unavailable" to "No disponible",
            "errorPasteFirst" to "Pega un enlace primero",
            "errorHttpOnly" to "Solo se admiten enlaces http/https",
            "errorPushFailed" to "No se pudo enviar al televisor, inténtalo de nuevo",
            "errorBusy" to "El televisor está ocupado, inténtalo más tarde",
            "errorMissingUrl" to "Falta la url",
            "errorUnknownControl" to "Acción de control desconocida",
            "errorNoPlayback" to "No hay reproducción activa",
            "playAccepted" to "Enviado al televisor",
            "backToControl" to "Volver al control",
            "missingLink" to "Falta el enlace",
            "invalidLink" to "Enlace no válido",
            "resolving" to "Iniciando reproducción",
            "delete" to "Eliminar"
        )
    )

    val keys: Set<String> = english.keys

    fun dictionary(language: SupportedLanguage): Map<String, String> {
        val selected = dictionaries[language] ?: english
        if (selected === english) return english
        val merged = LinkedHashMap<String, String>(english.size)
        english.forEach { (key, fallback) ->
            merged[key] = selected[key]?.takeIf { it.isNotBlank() } ?: fallback
        }
        return merged
    }

    fun t(language: SupportedLanguage, key: String): String {
        return dictionary(language)[key] ?: english[key] ?: key
    }

    fun resolve(
        queryLang: String? = null,
        headerLang: String? = null,
        acceptLanguage: String? = null
    ): SupportedLanguage {
        SupportedLanguage.fromCode(queryLang)?.let { return it }
        SupportedLanguage.fromCode(headerLang)?.let { return it }
        parseAcceptLanguage(acceptLanguage).forEach { candidate ->
            SupportedLanguage.fromCode(candidate)?.let { return it }
        }
        return SupportedLanguage.EN
    }

    fun resolve(request: HttpRequest): SupportedLanguage {
        return resolve(
            queryLang = request.query["lang"],
            headerLang = request.headers["x-balecast-lang"],
            acceptLanguage = request.headers["accept-language"]
        )
    }

    fun parseAcceptLanguage(header: String?): List<String> {
        if (header.isNullOrBlank()) return emptyList()
        return header.split(',')
            .map { part ->
                val bits = part.trim().split(';')
                val tag = bits[0].trim()
                val q = bits.getOrNull(1)?.substringAfter("q=", "1")?.toFloatOrNull() ?: 1f
                tag to q
            }
            .filter { it.first.isNotBlank() }
            .sortedByDescending { it.second }
            .map { it.first }
    }

    fun languagesJson(): String {
        return SupportedLanguage.registry.joinToString(prefix = "[", postfix = "]") { lang ->
            """{"code":"${lang.code}","name":"${HttpParser.jsonEscape(lang.nativeName)}"}"""
        }
    }

    fun dictionariesJson(): String {
        return buildString {
            append('{')
            SupportedLanguage.registry.forEachIndexed { index, lang ->
                if (index > 0) append(',')
                append('"').append(lang.code).append("\":{")
                dictionary(lang).entries.forEachIndexed { entryIndex, entry ->
                    if (entryIndex > 0) append(',')
                    append('"').append(HttpParser.jsonEscape(entry.key)).append("\":\"")
                    append(HttpParser.jsonEscape(entry.value)).append('"')
                }
                append('}')
            }
            append('}')
        }
    }
}
