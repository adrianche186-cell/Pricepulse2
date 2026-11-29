package com.adrian.pricepulse.data.scraper

/**
 * ProductParser este orchestratorul scrapers.
 *
 * Flux:
 * 1. Primește URL-ul
 * 2. Caută primul scraper care poate gestiona domeniul
 * 3. Rulează scraperul
 * 4. Dacă scraperul eșuează, încearcă următorul
 * 5. Returnează primul rezultat valid
 */
class ProductParser(
    private val scrapers: List<ProductScraper>
) {

    fun parse(url: String): ScrapeResult {

        if (url.isBlank()) {
            return ScrapeResult.Error("Empty URL")
        }

        val normalizedUrl = url.trim()

        val matchingScrapers = scrapers.filter { scraper ->
            try {
                scraper.canHandle(normalizedUrl)
            } catch (_: Exception) {
                false
            }
        }

        if (matchingScrapers.isEmpty()) {
            return ScrapeResult.Error("Site not supported")
        }

        for (scraper in matchingScrapers) {
            try {
                val result = scraper.scrape(normalizedUrl)

                if (result is ScrapeResult.Success) {
                    return result
                }

            } catch (_: Exception) {
                // continuă cu următorul scraper
            }
        }

        return ScrapeResult.Error("Scraping failed")
    }
}