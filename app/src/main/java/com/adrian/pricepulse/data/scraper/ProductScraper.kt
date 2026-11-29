package com.adrian.pricepulse.data.scraper

interface ProductScraper {

    fun canHandle(url: String): Boolean

    fun scrape(url: String): ScrapeResult

}