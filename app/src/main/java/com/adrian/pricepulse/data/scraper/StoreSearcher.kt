package com.adrian.pricepulse.data.scraper

import org.jsoup.Jsoup
import java.net.URI

/**
 * Gaseste in pagina de cautare a unui magazin linkurile catre pagini de produs.
 * Compararea reala se face apoi pe pagina produsului (EAN / MPN / SKU), nu pe lista de cautare.
 */
class StoreSearcher(
    private val fetcher: HtmlFetcher
) {

    fun candidateProductLinks(searchUrl: String, terms: List<String>, limit: Int = 3): List<String> {
        val html = fetcher.fetch(searchUrl)
        val doc = Jsoup.parse(html, searchUrl)
        val host = hostOf(searchUrl) ?: return emptyList()
        val normTerms = terms.map { norm(it) }.filter { it.length >= 3 }

        data class Link(val url: String, val score: Int)

        val links = doc.select("a[href]").mapNotNull { a ->
            val abs = a.absUrl("href").substringBefore('#')
            if (abs.isBlank() || !abs.startsWith("http")) return@mapNotNull null
            if (hostOf(abs) != host) return@mapNotNull null

            val path = runCatching { URI(abs).path.orEmpty() }.getOrDefault("")
            if (path.length < 6) return@mapNotNull null
            if (EXCLUDED.any { abs.contains(it, ignoreCase = true) }) return@mapNotNull null

            val haystack = norm(abs + " " + a.text() + " " + a.attr("title"))
            var score = 0
            if (normTerms.any { it in haystack }) score += 100
            if (path.count { it == '/' } >= 2) score += 5
            if (path.endsWith("/pd") || path.contains("/pd/") || path.contains("/p/") ||
                path.contains("/produs") || path.contains("/dp/")
            ) score += 20
            if (a.selectFirst("img") != null) score += 3
            Link(abs, score)
        }

        return links
            .distinctBy { it.url }
            .sortedByDescending { it.score }
            .take(limit)
            .map { it.url }
    }

    private fun hostOf(url: String): String? =
        runCatching { URI(url).host?.removePrefix("www.")?.lowercase() }.getOrNull()

    private fun norm(v: String) = v.uppercase().filter { it.isLetterOrDigit() }

    companion object {
        private val EXCLUDED = listOf(
            "/cauta", "/search", "/cos", "/cart", "/login", "/cont", "/account",
            "/checkout", "/wishlist", "/contact", "/blog", "/termeni", "javascript:"
        )
    }
}
