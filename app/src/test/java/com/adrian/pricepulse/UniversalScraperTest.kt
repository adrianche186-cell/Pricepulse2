package com.adrian.pricepulse

import com.adrian.pricepulse.data.scraper.HtmlFetcher
import com.adrian.pricepulse.data.scraper.ScrapeResult
import com.adrian.pricepulse.data.scraper.UniversalScraper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UniversalScraperTest {

    private fun scrape(html: String, url: String = "https://shop.example.ro/p/1"): ScrapeResult.Success {
        val fetcher = object : HtmlFetcher() {
            override fun fetch(url: String) = html
        }
        val result = UniversalScraper(fetcher).scrape(url)
        assertTrue("expected Success but was $result", result is ScrapeResult.Success)
        return result as ScrapeResult.Success
    }

    @Test
    fun jsonLd_price_and_identity() {
        val html = """
            <html><head><script type="application/ld+json">
            {"@type":"Product","name":"Test","sku":"ABC-123","mpn":"MPN9999",
             "gtin13":"5901234123457","brand":{"name":"Acme"},
             "offers":{"price":"1299.99","priceCurrency":"RON"}}
            </script></head><body><h1>Test Produs</h1></body></html>
        """.trimIndent()

        val data = scrape(html).data
        assertEquals(1299.99, data.priceValue!!, 0.001)
        assertEquals("RON", data.currency)
        assertEquals("5901234123457", data.ean)
        assertEquals("Acme", data.brand)
    }

    @Test
    fun invalid_ean_checksum_is_rejected() {
        val html = """<html><body><h1>X</h1><meta itemprop="gtin13" content="5901234123450"></body></html>"""
        assertEquals(null, scrape(html).data.ean)
    }

    @Test
    fun meta_price_preferred_over_unrelated_text() {
        val html = """
            <html><head>
              <meta property="product:price:amount" content="499.00">
              <meta property="product:price:currency" content="RON">
            </head><body><h1>Casti</h1><p>Livrare gratuita peste 150 lei</p></body></html>
        """.trimIndent()

        assertEquals(499.0, scrape(html).data.priceValue!!, 0.001)
    }
    @Test
    fun graph_ignores_recommended_product_and_accepts_small_price() {
        val html = """<h1>Produs principal</h1><script type="application/ld+json">{"@graph":[{"@type":"Product","name":"Accesoriu","offers":{"price":1,"priceCurrency":"RON"}},{"@type":"Product","name":"Produs principal","offers":[{"price":"9.99","priceCurrency":"RON"}]}]}</script>"""
        assertEquals(9.99, scrape(html).data.priceValue!!, 0.001)
    }
}
