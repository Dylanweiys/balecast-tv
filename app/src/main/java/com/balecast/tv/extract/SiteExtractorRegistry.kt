package com.balecast.tv.extract

class SiteExtractorRegistry(
    val extractors: List<SiteExtractor>
) {
    fun ids(): List<String> = extractors.map { it.id }

    fun extractorFor(url: String): SiteExtractor? = extractors.firstOrNull { it.canHandle(url) }

    fun extract(request: ExtractionRequest): ExtractionResult {
        var deferred: ExtractionResult.Fallback? = null
        for (extractor in extractors) {
            if (!extractor.canHandle(request.url)) continue
            val result = try {
                extractor.extract(request)
            } catch (e: Exception) {
                ExtractionResult.Fallback(
                    title = null,
                    detail = "${extractor.id} 解析失败：${e.javaClass.simpleName}"
                )
            } ?: continue
            when (result) {
                is ExtractionResult.Playable -> return result
                is ExtractionResult.Fallback -> {
                    if (extractor.claimsExclusively) return result
                    deferred = result
                }
            }
        }
        return deferred ?: ExtractionResult.Fallback(null, "没有可用的站点解析器")
    }

    companion object {
        fun default(): SiteExtractorRegistry {
            return SiteExtractorRegistry(
                listOf(
                    DirectStreamExtractor(),
                    BilibiliSiteExtractor(),
                    OlevodSiteExtractor(),
                    GenericCmsSiteExtractor()
                )
            )
        }
    }
}
