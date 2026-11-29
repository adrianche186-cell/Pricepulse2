package com.adrian.pricepulse.data.scraper

sealed class ScrapeResult {

    data class Success(
        val data: ScrapedProduct
    ) : ScrapeResult()

    data class Error(
        val message: String,
        val cause: Throwable? = null
    ) : ScrapeResult()

}