package com.adrian.pricepulse.data.scraper

import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import java.util.Locale

/**
 * UniversalScraper
 *
 * Contract:
 * - priceValue = valoare normala (ex: 6683.99), NU minor units
 * - currency = RON / EUR / USD / GBP
 * - fara conversie valutara
 *
 * Identity extraction:
 * - sku
 * - ean / gtin
 * - mpn
 * - brand
 * - model
 *
 * Compare readiness:
 * - poate livra identitate si din pagini produs
 * - poate incerca si din carduri/listari/search pages
 */
class UniversalScraper(
    private val fetcher: HtmlFetcher
) : ProductScraper {

    override fun canHandle(url: String): Boolean = true

    override fun scrape(url: String): ScrapeResult {
        return try {
            scrapeHtml(url, fetcher.fetch(url))
        } catch (e: Exception) {
            ScrapeResult.Error("Eroare scrape: ${e.message ?: "unknown"}", e)
        }
    }

    /** Parseaza HTML deja obtinut (ex. randat de WebView pentru pagini JavaScript). */
    fun scrapeHtml(url: String, html: String): ScrapeResult {
        return try {
            val doc = Parser.htmlParser().parseInput(html, url)

            val title = extractTitle(doc)
            val imageUrl = extractImage(doc)
            val inStock = extractStock(doc)

            val selectorPrice = extractSelectorPrice(url, doc)
            val structuredPrice = extractStructuredPrice(doc)
            val jsonLdPrice = extractPriceFromJsonLd(doc)
            val textPrice = extractPriceFromText(doc)

            val finalPrice = chooseBestPrice(
                selectorPrice,
                structuredPrice,
                jsonLdPrice,
                textPrice
            )

            val identity = extractIdentity(doc)

            if (
                title == null &&
                imageUrl == null &&
                finalPrice == null &&
                identity.isEmpty()
            ) {
                ScrapeResult.Error("Nu s-au găsit date utile (universal).")
            } else {
                ScrapeResult.Success(
                    ScrapedProduct(
                        title = title,
                        imageUrl = imageUrl,
                        priceValue = finalPrice?.amount,
                        currency = finalPrice?.currency,
                        inStock = inStock,
                        sku = identity.sku,
                        ean = identity.ean,
                        mpn = identity.mpn,
                        brand = identity.brand,
                        model = identity.model
                    )
                )
            }
        } catch (e: Exception) {
            ScrapeResult.Error("Eroare scrape: ${e.message ?: "unknown"}", e)
        }
    }

    // =========================
    // TITLE
    // =========================

    private fun extractTitle(doc: Document): String? {
        val h1 = doc.selectFirst("h1")
            ?.text()
            ?.trim()
            ?.takeIf { it.isNotBlank() }
        if (h1 != null) return h1

        val ogTitle = doc.selectFirst("""meta[property=og:title]""")
            ?.attr("content")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
        if (ogTitle != null) return ogTitle

        val twitterTitle = doc.selectFirst("""meta[name=twitter:title]""")
            ?.attr("content")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
        if (twitterTitle != null) return twitterTitle

        return doc.title()
            .trim()
            .takeIf { it.isNotBlank() }
    }

    // =========================
    // IDENTITY EXTRACTION
    // =========================

    private fun extractIdentity(doc: Document): Identity {
        val pageText = doc.text()
        val html = doc.html()

        val sku = extractSku(doc, pageText, html)
        val ean = extractEan(doc, pageText, html)
        val mpn = extractMpn(doc, pageText, html)
        val brand = extractBrand(doc, pageText, html)
        val model = extractModel(doc, pageText, html)

        return Identity(
            sku = sku,
            ean = ean,
            mpn = mpn,
            brand = brand,
            model = model
        )
    }

    private fun extractSku(
        doc: Document,
        pageText: String,
        html: String
    ): String? {
        val metaValue = listOf(
            """meta[itemprop=sku]""",
            """meta[name=sku]""",
            """meta[property=product:sku]""",
            """meta[property=og:sku]"""
        ).asSequence()
            .mapNotNull { doc.selectFirst(it)?.attr("content")?.trim() }
            .firstOrNull { looksLikeUsefulIdentity(it) }

        if (metaValue != null) return normalizeIdentityValue(metaValue)

        val jsonPatterns = listOf(
            Regex("""(?i)"sku"\s*:\s*"([^"]{3,80})""""),
            Regex("""(?i)"product[_ ]?code"\s*:\s*"([^"]{3,80})""""),
            Regex("""(?i)"retailer[_ ]?item[_ ]?id"\s*:\s*"([^"]{3,80})"""")
        )

        for (pattern in jsonPatterns) {
            val match = pattern.find(html)
            val value = match?.groupValues?.getOrNull(1)
            if (looksLikeUsefulIdentity(value)) {
                return normalizeIdentityValue(value)
            }
        }

        val textPatterns = listOf(
            Regex("""(?i)\bsku\b\s*[:#\-]?\s*([A-Z0-9][A-Z0-9._/\-]{2,60})"""),
            Regex("""(?i)\bcod produs\b\s*[:#\-]?\s*([A-Z0-9][A-Z0-9._/\-]{2,60})"""),
            Regex("""(?i)\bproduct code\b\s*[:#\-]?\s*([A-Z0-9][A-Z0-9._/\-]{2,60})"""),
            Regex("""(?i)\bcod articol\b\s*[:#\-]?\s*([A-Z0-9][A-Z0-9._/\-]{2,60})"""),
            Regex("""(?i)\bpart number\b\s*[:#\-]?\s*([A-Z0-9][A-Z0-9._/\-]{2,60})""")
        )

        for (pattern in textPatterns) {
            val match = pattern.find(pageText)
            val value = match?.groupValues?.getOrNull(1)
            if (looksLikeUsefulIdentity(value)) {
                return normalizeIdentityValue(value)
            }
        }

        return null
    }

    private fun extractEan(
        doc: Document,
        pageText: String,
        html: String
    ): String? {
        val metaValue = listOf(
            """meta[itemprop=gtin13]""",
            """meta[itemprop=gtin]""",
            """meta[name=ean]""",
            """meta[name=gtin13]"""
        ).asSequence()
            .mapNotNull { doc.selectFirst(it)?.attr("content")?.trim() }
            .firstOrNull { looksLikeLikelyEan(it) }

        if (metaValue != null) return normalizeIdentityValue(metaValue)

        val patterns = listOf(
            Regex("""(?i)"gtin13"\s*:\s*"([0-9]{8,14})""""),
            Regex("""(?i)"gtin"\s*:\s*"([0-9]{8,14})""""),
            Regex("""(?i)"ean"\s*:\s*"([0-9]{8,14})""""),
            Regex("""(?i)\bean\b\s*[:#\-]?\s*([0-9]{8,14})"""),
            Regex("""(?i)\bgtin(?:13)?\b\s*[:#\-]?\s*([0-9]{8,14})""")
        )

        for (pattern in patterns) {
            val match = pattern.find("$html $pageText")
            val value = match?.groupValues?.getOrNull(1)
            if (looksLikeLikelyEan(value)) {
                return normalizeIdentityValue(value)
            }
        }

        return null
    }

    private fun extractMpn(
        doc: Document,
        pageText: String,
        html: String
    ): String? {
        val metaValue = listOf(
            """meta[itemprop=mpn]""",
            """meta[name=mpn]""",
            """meta[property=product:mpn]"""
        ).asSequence()
            .mapNotNull { doc.selectFirst(it)?.attr("content")?.trim() }
            .firstOrNull { looksLikeUsefulIdentity(it) }

        if (metaValue != null) return normalizeIdentityValue(metaValue)

        val patterns = listOf(
            Regex("""(?i)"mpn"\s*:\s*"([^"]{3,80})""""),
            Regex("""(?i)\bmpn\b\s*[:#\-]?\s*([A-Z0-9][A-Z0-9._/\-]{2,80})"""),
            Regex("""(?i)\bmodel number\b\s*[:#\-]?\s*([A-Z0-9][A-Z0-9._/\-]{2,80})"""),
            Regex("""(?i)\bcod model\b\s*[:#\-]?\s*([A-Z0-9][A-Z0-9._/\-]{2,80})""")
        )

        for (pattern in patterns) {
            val match = pattern.find("$html $pageText")
            val value = match?.groupValues?.getOrNull(1)
            if (looksLikeUsefulIdentity(value)) {
                return normalizeIdentityValue(value)
            }
        }

        return null
    }

    private fun extractBrand(
        doc: Document,
        pageText: String,
        html: String
    ): String? {
        val metaValue = listOf(
            """meta[property=product:brand]""",
            """meta[itemprop=brand]""",
            """meta[name=brand]"""
        ).asSequence()
            .mapNotNull { doc.selectFirst(it)?.attr("content")?.trim() }
            .firstOrNull { it.isNotBlank() }

        if (metaValue != null) return cleanupLabelValue(metaValue)

        val jsonPattern = Regex(
            """"brand"\s*:\s*(\{[^}]*"name"\s*:\s*"([^"]+)"[^}]*\}|"(.*?)")""",
            RegexOption.IGNORE_CASE
        )
        val jsonMatch = jsonPattern.find(html)
        if (jsonMatch != null) {
            val value = jsonMatch.groupValues[2].ifBlank { jsonMatch.groupValues[3] }
            if (value.isNotBlank()) return cleanupLabelValue(value)
        }

        val textPatterns = listOf(
            Regex("""(?i)\bbrand\b\s*:\s*([A-Za-z0-9][A-Za-z0-9 .&+\-]{1,50})"""),
            Regex("""(?i)\bmarca\b\s*:\s*([A-Za-z0-9][A-Za-z0-9 .&+\-]{1,50})""")
        )

        for (pattern in textPatterns) {
            val match = pattern.find(pageText)
            val value = match?.groupValues?.getOrNull(1)
            if (!value.isNullOrBlank()) return cleanupLabelValue(value)
        }

        return null
    }

    private fun extractModel(
        doc: Document,
        pageText: String,
        html: String
    ): String? {
        val metaValue = listOf(
            """meta[itemprop=model]""",
            """meta[name=model]"""
        ).asSequence()
            .mapNotNull { doc.selectFirst(it)?.attr("content")?.trim() }
            .firstOrNull { it.isNotBlank() }

        if (metaValue != null) return cleanupLabelValue(metaValue)

        val patterns = listOf(
            Regex("""(?i)"model"\s*:\s*"([^"]{3,80})""""),
            Regex("""(?i)\bmodel\b\s*:\s*([A-Z0-9][A-Z0-9._/\- ]{2,60})"""),
            Regex("""(?i)\bmodel number\b\s*:\s*([A-Z0-9][A-Z0-9._/\- ]{2,60})""")
        )

        for (pattern in patterns) {
            val match = pattern.find("$html $pageText")
            val value = match?.groupValues?.getOrNull(1)
            if (!value.isNullOrBlank()) {
                return cleanupLabelValue(value)
            }
        }

        return null
    }

    private fun looksLikeUsefulIdentity(value: String?): Boolean {
        val clean = value?.trim().orEmpty()
        if (clean.length < 3) return false

        val lower = clean.lowercase(Locale.getDefault())
        if (lower == "null" || lower == "n/a" || lower == "-") return false
        if (lower == "sku" || lower == "mpn" || lower == "ean") return false

        return true
    }

    private fun looksLikeLikelyEan(value: String?): Boolean {
        val clean = value?.trim().orEmpty()
        if (!clean.matches(Regex("""^[0-9]{8,14}$"""))) return false
        return hasValidGtinChecksum(clean)
    }

    // GTIN-8/12/13/14: cifra de control (elimina numere oarecare din pagina)
    private fun hasValidGtinChecksum(code: String): Boolean {
        if (code.length !in listOf(8, 12, 13, 14)) return false
        val digits = code.map { it - '0' }
        val sum = digits.dropLast(1).reversed().withIndex().sumOf { (i, d) -> if (i % 2 == 0) d * 3 else d }
        return (10 - sum % 10) % 10 == digits.last()
    }

    private fun normalizeIdentityValue(value: String?): String? {
        val clean = value
            ?.trim()
            ?.replace(Regex("""\s+"""), "")
            ?.takeIf { it.isNotBlank() }
            ?: return null
        return clean
    }

    private fun cleanupLabelValue(value: String?): String? {
        return value
            ?.trim()
            ?.replace(Regex("""\s+"""), " ")
            ?.takeIf { it.isNotBlank() }
    }

    // =========================
    // PRICE LOGIC
    // =========================

    private fun chooseBestPrice(vararg matches: PriceMatch?): PriceMatch? {
        val candidates = matches.filterNotNull()
        if (candidates.isEmpty()) return null

        val reliable = candidates.filter { it.score >= 500 }
        val pool = reliable.ifEmpty { candidates.filter { it.score >= 350 } }
        return pool.maxWithOrNull(compareBy<PriceMatch>({ candidate ->
            pool.count { other ->
                (candidate.currency == null || other.currency == null || candidate.currency == other.currency) &&
                    kotlin.math.abs(candidate.amount - other.amount) <= 0.02
            }
        }, { it.score }))
    }

    private fun extractSelectorPrice(url: String, doc: Document): PriceMatch? {
        return when {
            url.contains("emag.", ignoreCase = true) -> extractEmagPrice(doc)
            url.contains("altex.", ignoreCase = true) -> extractAltexPrice(doc)
            url.contains("pcgarage.", ignoreCase = true) -> extractPcGaragePrice(doc)
            url.contains("amazon.", ignoreCase = true) -> extractAmazonPrice(doc)
            else -> extractGenericSelectorPrice(doc, guessCurrencyFromText(doc.html()))
        }
    }

    private fun extractEmagPrice(doc: Document): PriceMatch? {
        val selectors = listOf(
            "p.product-new-price",
            ".product-new-price",
            "[data-zone=main] .product-new-price"
        )

        return extractBySelectors(
            doc = doc,
            selectors = selectors,
            defaultCurrency = "RON",
            baseScore = 900
        )
    }

    private fun extractAltexPrice(doc: Document): PriceMatch? {
        val selectors = listOf(
            ".Price-int",
            ".Product-price .Price-int",
            ".price-reduced .Price-int",
            ".price-container .Price-int",
            ".product-price-current",
            "[data-testid=product-price]",
            ".price"
        )

        return extractBySelectors(
            doc = doc,
            selectors = selectors,
            defaultCurrency = "RON",
            baseScore = 850
        )
    }

    private fun extractPcGaragePrice(doc: Document): PriceMatch? {
        val selectors = listOf(
            ".product_page_price",
            ".product_page_price .price",
            ".product_page_price ins",
            ".product_page_price strong",
            ".price-box",
            ".price",
            "[itemprop=price]"
        )

        return extractBySelectors(
            doc = doc,
            selectors = selectors,
            defaultCurrency = "RON",
            baseScore = 980
        )
    }

    private fun extractAmazonPrice(doc: Document): PriceMatch? {
        val selectors = listOf(
            ".a-price .a-offscreen",
            "#corePriceDisplay_desktop_feature_div .a-offscreen",
            "#apex_desktop .a-offscreen",
            ".reinventPricePriceToPayMargin .a-offscreen"
        )

        return extractBySelectors(
            doc = doc,
            selectors = selectors,
            defaultCurrency = guessCurrencyFromText(doc.html()),
            baseScore = 880
        )
    }

    private fun extractGenericSelectorPrice(
        doc: Document,
        defaultCurrency: String?
    ): PriceMatch? {
        val selectors = listOf(
            "[itemprop=price]",
            ".price",
            ".product-price",
            ".final-price",
            ".special-price .price",
            ".sale-price",
            ".current-price",
            ".price-current",
            ".our-price",
            ".regular-price",
            ".product-new-price",
            ".Price-int"
        )

        return extractBySelectors(
            doc = doc,
            selectors = selectors,
            defaultCurrency = defaultCurrency,
            baseScore = 700
        )
    }

    private fun extractBySelectors(
        doc: Document,
        selectors: List<String>,
        defaultCurrency: String?,
        baseScore: Int
    ): PriceMatch? {
        val candidates = mutableListOf<PriceMatch>()

        for (selector in selectors) {
            val elements = doc.select(selector)

            for (element in elements) {
                if (excludedPrice(element)) continue
                val fromSplit = parseSplitPriceElement(
                    element = element,
                    defaultCurrency = defaultCurrency,
                    baseScore = baseScore
                )

                if (fromSplit != null) {
                    candidates.add(fromSplit)
                }

                val raw = pickBestRawPriceText(element)
                val parsed = parsePriceTextWithCurrency(
                    raw = raw,
                    defaultCurrency = defaultCurrency
                )

                if (parsed != null) {
                    val context = buildElementContext(element)
                    val score = baseScore + contextScore(context)
                    candidates.add(
                        PriceMatch(
                            amount = parsed.amount,
                            currency = parsed.currency,
                            score = score,
                            source = "selector"
                        )
                    )
                }
            }
        }

        return pickBestCandidate(candidates)
    }

    private fun extractStructuredPrice(doc: Document): PriceMatch? {
        val candidates = mutableListOf<PriceMatch>()

        val currency = listOf(
            """meta[itemprop=priceCurrency]""",
            """meta[property=product:price:currency]""",
            """meta[property=og:price:currency]""",
            """meta[property=product:sale_price:currency]"""
        ).asSequence()
            .mapNotNull { selector ->
                doc.selectFirst(selector)
                    ?.attr("content")
                    ?.trim()
                    ?.let { normalizeCurrency(it) }
            }
            .firstOrNull()
            ?: guessCurrencyFromText(doc.html())

        listOf(
            """meta[itemprop=price]""",
            """meta[property=product:price:amount]""",
            """meta[property=og:price:amount]""",
            """meta[property=product:sale_price:amount]""",
            """meta[name=price]"""
        ).forEach { selector ->
            doc.select(selector).forEach priceElement@{ element ->
                val raw = element.attr("content").trim()
                if (raw.isBlank()) return@priceElement

                val amount = parseFlexibleNumber(raw) ?: return@priceElement
                if (!isReasonableAmount(amount)) return@priceElement

                candidates.add(
                    PriceMatch(
                        amount = amount,
                        currency = currency,
                        score = 820,
                        source = "structured"
                    )
                )
            }
        }

        doc.select("[itemprop=price]").forEach { element ->
            if (excludedPrice(element)) return@forEach
            val raw = listOf(
                element.attr("content"),
                element.attr("value"),
                element.ownText(),
                element.text()
            ).firstOrNull { it.isNotBlank() }.orEmpty()

            if (raw.isBlank()) return@forEach

            val amount = parseFlexibleNumber(raw) ?: return@forEach
            if (!isReasonableAmount(amount)) return@forEach

            candidates.add(
                PriceMatch(
                    amount = amount,
                    currency = currency,
                    score = 800 + contextScore(buildElementContext(element)),
                    source = "structured"
                )
            )
        }

        return pickBestCandidate(candidates)
    }

    private fun extractPriceFromJsonLd(doc: Document): PriceMatch? {
        val products = mutableListOf<org.json.JSONObject>()
        fun isProduct(value: org.json.JSONObject): Boolean {
            fun matches(type: String): Boolean =
                type.substringAfterLast('/').substringAfterLast(':').equals("Product", true)
            return when (val type = value.opt("@type")) {
                is String -> matches(type)
                is org.json.JSONArray -> (0 until type.length()).any { matches(type.optString(it)) }
                else -> false
            }
        }
        fun walk(value: Any?) {
            when (value) {
                is org.json.JSONArray -> for (i in 0 until value.length()) walk(value.opt(i))
                is org.json.JSONObject -> {
                    if (isProduct(value) && value.has("offers")) products.add(value)
                    walk(value.opt("@graph"))
                    walk(value.opt("mainEntity"))
                }
            }
        }
        for (script in doc.getElementsByTag("script")) {
            if (!script.attr("type").substringBefore(';').trim().equals("application/ld+json", true)) continue
            val raw = script.data().ifBlank { script.html() }.trim().removePrefix("\uFEFF")
            runCatching { walk(org.json.JSONTokener(raw).nextValue()) }
        }
        fun normalized(value: String): String = value.trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)
        val title = normalized(extractTitle(doc).orEmpty())
        val unique = products.distinctBy { it.toString() }
        val exact = unique.filter { normalized(it.optString("name")) == title && title.isNotBlank() }
        val partial = unique.filter {
            val name = normalized(it.optString("name"))
            name.isNotBlank() && title.contains(name)
        }
        val product = exact.singleOrNull()
            ?: (if (exact.isEmpty()) partial.singleOrNull() else null)
            ?: unique.singleOrNull()
            ?: return null
        val candidates = mutableListOf<PriceMatch>()
        fun offer(value: Any?, inherited: String?) {
            when (value) {
                is org.json.JSONArray -> for (i in 0 until value.length()) offer(value.opt(i), inherited)
                is org.json.JSONObject -> {
                    val currency = normalizeCurrency(value.optString("priceCurrency")) ?: inherited
                    val price = parseFlexibleNumber(value.optString("price"))
                    if (price != null && isReasonableAmount(price)) candidates.add(PriceMatch(price, currency, 900, "jsonld_price"))
                    else if (value.has("offers")) offer(value.opt("offers"), currency)
                    else if (value.has("priceSpecification")) offer(value.opt("priceSpecification"), currency)
                    else if (value.optString("lowPrice") == value.optString("highPrice")) {
                        val low = parseFlexibleNumber(value.optString("lowPrice"))
                        if (low != null && isReasonableAmount(low)) candidates.add(PriceMatch(low, currency, 700, "jsonld_aggregate"))
                    }
                }
            }
        }
        offer(product.opt("offers"), normalizeCurrency(product.optString("priceCurrency")))
        return candidates.distinctBy { it.amount to it.currency }.singleOrNull()
    }

    private fun excludedPrice(element: Element): Boolean = (listOf(element) + element.parents()).any {
        it.tagName() in setOf("del", "s", "strike", "footer", "aside") ||
            Regex("(?i)(old.price|price.old|pret.vechi|line-through|recommend|carousel|installment|voucher|shipping|accessor|monthly)").containsMatchIn(it.className() + " " + it.id() + " " + it.attr("style"))
    }

    private fun extractPriceFromText(doc: Document): PriceMatch? {
        val clean = doc.clone()
        clean.select("body *").toList().filter { excludedPrice(it) }.forEach { it.remove() }
        val fullText = clean.text()
        if (fullText.isBlank()) return null

        val candidates = mutableListOf<PriceMatch>()

        val suffixCodeRegex = Regex(
            """(?<!\w)(\d[\d\s.,]*\d)\s*(lei|ron|eur|usd|gbp)(?!\w)""",
            setOf(RegexOption.IGNORE_CASE)
        )

        val prefixCodeRegex = Regex(
            """(?<!\w)(lei|ron|eur|usd|gbp)\s*(\d[\d\s.,]*\d)""",
            setOf(RegexOption.IGNORE_CASE)
        )

        val suffixSymbolRegex = Regex(
            """(?<!\w)(\d[\d\s.,]*\d)\s*([€£$])"""
        )

        val prefixSymbolRegex = Regex(
            """([€£$])\s*(\d[\d\s.,]*\d)"""
        )

        suffixCodeRegex.findAll(fullText).forEach { match ->
            val amount = parseFlexibleNumber(match.groupValues[1]) ?: return@forEach
            val currency = normalizeCurrency(match.groupValues[2])
            if (!isReasonableAmount(amount)) return@forEach

            val context = extractContext(fullText, match.range.first, match.range.last)
            candidates.add(
                PriceMatch(
                    amount = amount,
                    currency = currency,
                    score = 300 + contextScore(context),
                    source = "text_suffix_code"
                )
            )
        }

        prefixCodeRegex.findAll(fullText).forEach { match ->
            val currency = normalizeCurrency(match.groupValues[1])
            val amount = parseFlexibleNumber(match.groupValues[2]) ?: return@forEach
            if (!isReasonableAmount(amount)) return@forEach

            val context = extractContext(fullText, match.range.first, match.range.last)
            candidates.add(
                PriceMatch(
                    amount = amount,
                    currency = currency,
                    score = 300 + contextScore(context),
                    source = "text_prefix_code"
                )
            )
        }

        suffixSymbolRegex.findAll(fullText).forEach { match ->
            val amount = parseFlexibleNumber(match.groupValues[1]) ?: return@forEach
            val currency = normalizeCurrency(match.groupValues[2])
            if (!isReasonableAmount(amount)) return@forEach

            val context = extractContext(fullText, match.range.first, match.range.last)
            candidates.add(
                PriceMatch(
                    amount = amount,
                    currency = currency,
                    score = 280 + contextScore(context),
                    source = "text_suffix_symbol"
                )
            )
        }

        prefixSymbolRegex.findAll(fullText).forEach { match ->
            val currency = normalizeCurrency(match.groupValues[1])
            val amount = parseFlexibleNumber(match.groupValues[2]) ?: return@forEach
            if (!isReasonableAmount(amount)) return@forEach

            val context = extractContext(fullText, match.range.first, match.range.last)
            candidates.add(
                PriceMatch(
                    amount = amount,
                    currency = currency,
                    score = 280 + contextScore(context),
                    source = "text_prefix_symbol"
                )
            )
        }

        return pickBestCandidate(candidates)
    }

    private fun parseSplitPriceElement(
        element: Element,
        defaultCurrency: String?,
        baseScore: Int
    ): PriceMatch? {
        val whole = element.ownText()
            .replace("\u00A0", "")
            .replace(" ", "")
            .trim()

        val decimals = element.selectFirst("sup")
            ?.text()
            ?.replace("\u00A0", "")
            ?.replace(" ", "")
            ?.filter { it.isDigit() }

        val wholeDigits = whole.replace(Regex("[^0-9.,]"), "")
        if (wholeDigits.isBlank()) {
            val htmlFallback = parseSplitPriceFromHtml(element.html(), defaultCurrency)
            if (htmlFallback != null) {
                return htmlFallback.copy(
                    score = htmlFallback.score + baseScore
                )
            }
            return null
        }

        if (!decimals.isNullOrBlank()) {
            val intPart = wholeDigits.replace(".", "").replace(",", "")
            val value = "$intPart.${decimals.padEnd(2, '0')}".toDoubleOrNull() ?: return null
            if (!isReasonableAmount(value)) return null

            val currency = detectCurrencyFromRaw(element.text()) ?: defaultCurrency
            return PriceMatch(
                amount = value,
                currency = currency,
                score = baseScore + 150 + contextScore(buildElementContext(element)),
                source = "split_price"
            )
        }

        val htmlFallback = parseSplitPriceFromHtml(element.html(), defaultCurrency)
        if (htmlFallback != null) {
            return htmlFallback.copy(
                score = htmlFallback.score + baseScore
            )
        }

        return null
    }

    private fun parseSplitPriceFromHtml(
        html: String,
        defaultCurrency: String?
    ): PriceMatch? {
        val regex = Regex(
            """([0-9]{1,3}(?:\.[0-9]{3})+|[0-9]+)\s*<sup[^>]*>\s*([0-9]{1,2})\s*</sup>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )

        val match = regex.find(html) ?: return null

        val intPart = match.groupValues[1]
            .replace(".", "")
            .replace(",", "")

        val decPart = match.groupValues[2].padEnd(2, '0')

        val value = "$intPart.$decPart".toDoubleOrNull() ?: return null
        if (!isReasonableAmount(value)) return null

        val currency = detectCurrencyFromRaw(html) ?: defaultCurrency

        return PriceMatch(
            amount = value,
            currency = currency,
            score = 120,
            source = "split_html"
        )
    }

    private fun parsePriceTextWithCurrency(
        raw: String,
        defaultCurrency: String?
    ): PriceMatch? {
        if (raw.isBlank()) return null

        val currency = detectCurrencyFromRaw(raw) ?: defaultCurrency

        val cleaned = raw
            .replace("RON", "", ignoreCase = true)
            .replace("LEI", "", ignoreCase = true)
            .replace("EUR", "", ignoreCase = true)
            .replace("USD", "", ignoreCase = true)
            .replace("GBP", "", ignoreCase = true)
            .replace("€", "")
            .replace("$", "")
            .replace("£", "")
            .trim()

        val amount = parseFlexibleNumber(cleaned) ?: return null
        if (!isReasonableAmount(amount)) return null

        return PriceMatch(
            amount = amount,
            currency = currency,
            score = 100,
            source = "raw"
        )
    }

    private fun pickBestRawPriceText(element: Element): String {
        return listOf(
            element.attr("content"),
            element.attr("data-price"),
            element.attr("data-price-amount"),
            element.ownText(),
            element.text(),
            stripHtmlTags(element.html())
        ).firstOrNull { it.isNotBlank() }.orEmpty()
    }

    private fun stripHtmlTags(html: String): String {
        return html
            .replace(Regex("<[^>]+>"), " ")
            .replace("&nbsp;", " ")
            .trim()
    }

    private fun pickBestCandidate(candidates: List<PriceMatch>): PriceMatch? {
        if (candidates.isEmpty()) return null

        return candidates
            .filter { isReasonableAmount(it.amount) }
            .maxWithOrNull(
                compareBy<PriceMatch>(
                    { it.score },
                    { -it.amount }
                )
            )
    }

    private fun contextScore(context: String): Int {
        val c = context.lowercase(Locale.getDefault())
        var score = 0

        if (c.contains("product-new-price")) score += 300
        if (c.contains("product_page_price")) score += 320
        if (c.contains("price-int")) score += 280
        if (c.contains("a-price")) score += 260
        if (c.contains("itemprop=\"price\"")) score += 220
        if (c.contains("pricecurrency")) score += 120
        if (c.contains("price")) score += 70
        if (c.contains("preț")) score += 70
        if (c.contains("pret")) score += 70
        if (c.contains("lei")) score += 50
        if (c.contains("ron")) score += 50
        if (c.contains("€")) score += 50
        if (c.contains("eur")) score += 50
        if (c.contains("adaug")) score += 60
        if (c.contains("cos")) score += 50
        if (c.contains("cart")) score += 50
        if (c.contains("cumpara")) score += 50
        if (c.contains("cumpără")) score += 50
        if (c.contains("în stoc")) score += 40
        if (c.contains("in stoc")) score += 40

        if (c.contains("lowprice")) score -= 220
        if (c.contains("highprice")) score -= 80
        if (c.contains("rata")) score -= 300
        if (c.contains("rate")) score -= 300
        if (c.contains("luna")) score -= 260
        if (c.contains("lună")) score -= 260
        if (c.contains("monthly")) score -= 260
        if (c.contains("leasing")) score -= 260
        if (c.contains("buyback")) score -= 160
        if (c.contains("voucher")) score -= 140
        if (c.contains("transport")) score -= 140
        if (c.contains("livrare")) score -= 140
        if (c.contains("delivery")) score -= 140
        if (c.contains("garantie")) score -= 160
        if (c.contains("garanție")) score -= 160
        if (c.contains("protect")) score -= 160
        if (c.contains("asigur")) score -= 160
        if (c.contains("dobanda")) score -= 200
        if (c.contains("dobândă")) score -= 200
        if (c.contains("de la")) score -= 120
        if (c.contains("ghz")) score -= 350
        if (c.contains("hz")) score -= 280
        if (c.contains("gb")) score -= 220
        if (c.contains("tb")) score -= 220
        if (c.contains("rtx")) score -= 320
        if (c.contains("intel")) score -= 120
        if (c.contains("ultra")) score -= 80
        if (c.contains("cache")) score -= 120

        return score
    }

    private fun extractContext(text: String, start: Int, end: Int): String {
        val from = (start - 100).coerceAtLeast(0)
        val to = (end + 100).coerceAtMost(text.length)
        return text.substring(from, to)
    }

    private fun isReasonableAmount(amount: Double): Boolean {
        return amount in 0.01..1_000_000.0
    }

    private fun detectCurrencyFromRaw(raw: String): String? {
        val lower = raw.lowercase(Locale.getDefault())

        return when {
            lower.contains("€") || lower.contains("eur") -> "EUR"
            lower.contains("£") || lower.contains("gbp") -> "GBP"
            lower.contains("$") || lower.contains("usd") -> "USD"
            lower.contains("lei") || lower.contains("ron") -> "RON"
            else -> null
        }
    }

    private fun guessCurrencyFromText(text: String): String? {
        val lower = text.lowercase(Locale.getDefault())

        return when {
            lower.contains("€") ||
                    lower.contains(" eur") ||
                    lower.contains("eur ") ||
                    lower.contains("\"eur\"") ||
                    lower.contains("currency\":\"eur") -> "EUR"

            lower.contains("£") ||
                    lower.contains(" gbp") ||
                    lower.contains("gbp ") ||
                    lower.contains("\"gbp\"") ||
                    lower.contains("currency\":\"gbp") -> "GBP"

            lower.contains("$") ||
                    lower.contains(" usd") ||
                    lower.contains("usd ") ||
                    lower.contains("\"usd\"") ||
                    lower.contains("currency\":\"usd") -> "USD"

            lower.contains(" lei") ||
                    lower.contains(" ron") ||
                    lower.contains("lei ") ||
                    lower.contains("ron ") ||
                    lower.contains("\"ron\"") ||
                    lower.contains("currency\":\"ron") -> "RON"

            else -> null
        }
    }

    private fun normalizeCurrency(raw: String?): String? {
        val value = raw?.trim()?.uppercase(Locale.getDefault()) ?: return null

        return when (value) {
            "RON", "LEI" -> "RON"
            "EUR", "€" -> "EUR"
            "USD", "$" -> "USD"
            "GBP", "£" -> "GBP"
            else -> null
        }
    }

    private fun parseFlexibleNumber(input: String): Double? {
        val value = input.trim()
            .replace("\u00A0", "")
            .replace(" ", "")

        if (value.isBlank()) return null

        val lastComma = value.lastIndexOf(',')
        val lastDot = value.lastIndexOf('.')

        val decimalSeparator = when {
            lastComma >= 0 && lastDot >= 0 -> {
                if (lastComma > lastDot) ',' else '.'
            }
            lastComma >= 0 -> ','
            lastDot >= 0 -> '.'
            else -> null
        }

        if (decimalSeparator == null) {
            return value.toDoubleOrNull()
        }

        val decimalIndex = value.lastIndexOf(decimalSeparator)
        val digitsAfterSeparator = value.length - decimalIndex - 1
        val looksLikeDecimal = digitsAfterSeparator in 1..2

        return if (looksLikeDecimal) {
            val integerPart = value.substring(0, decimalIndex)
                .replace(",", "")
                .replace(".", "")
            val decimalPart = value.substring(decimalIndex + 1)
            "$integerPart.$decimalPart".toDoubleOrNull()
        } else {
            value.replace(",", "")
                .replace(".", "")
                .toDoubleOrNull()
        }
    }

    // =========================
    // IMAGE
    // =========================

    private fun extractImage(doc: Document): String? {
        val preferredSelectors = listOf(
            ".product-gallery img[src]",
            ".product-image img[src]",
            ".product-images img[src]",
            ".product-photo img[src]",
            ".product-media img[src]",
            ".gallery img[src]",
            ".pdp-gallery img[src]",
            ".images img[src]",
            ".swiper-slide img[src]",
            ".slick-slide img[src]",
            ".item-image img[src]",
            ".main-image img[src]",
            "img[itemprop=image][src]"
        )

        for (selector in preferredSelectors) {
            val candidate = doc.select(selector)
                .asSequence()
                .mapNotNull { element ->
                    val src = normalizeImageSrc(element)
                    if (src.isBlank()) return@mapNotNull null
                    if (!isLikelyProductImage(element, src)) return@mapNotNull null
                    src to imageScore(element, src)
                }
                .maxByOrNull { it.second }
                ?.first

            if (!candidate.isNullOrBlank()) {
                return candidate
            }
        }

        val ogImage = doc.selectFirst("""meta[property=og:image]""")
            ?.attr("content")
            ?.trim()

        if (!ogImage.isNullOrBlank() && !looksLikeLogoUrl(ogImage)) {
            return ogImage
        }

        val twitterImage = doc.selectFirst("""meta[name=twitter:image]""")
            ?.attr("content")
            ?.trim()

        if (!twitterImage.isNullOrBlank() && !looksLikeLogoUrl(twitterImage)) {
            return twitterImage
        }

        return doc.select("img[src]")
            .asSequence()
            .mapNotNull { element ->
                val src = normalizeImageSrc(element)
                if (src.isBlank()) return@mapNotNull null
                if (!isLikelyProductImage(element, src)) return@mapNotNull null
                src to imageScore(element, src)
            }
            .sortedByDescending { it.second }
            .map { it.first }
            .firstOrNull()
    }

    private fun normalizeImageSrc(element: Element): String {
        val candidates = listOf(
            element.attr("abs:data-zoom-image").trim(),
            element.attr("abs:data-large-image").trim(),
            element.attr("abs:data-src").trim(),
            element.attr("abs:data-original").trim(),
            element.attr("abs:data-lazy").trim(),
            element.attr("abs:src").trim()
        )

        return candidates.firstOrNull { it.isNotBlank() } ?: ""
    }

    private fun isLikelyProductImage(element: Element, src: String): Boolean {
        if (src.isBlank()) return false
        if (src.startsWith("data:", ignoreCase = true)) return false
        if (src.contains("sprite", ignoreCase = true)) return false
        if (looksLikeLogoUrl(src)) return false

        val alt = element.attr("alt")
        val className = element.className()
        val id = element.id()
        val parentClass = element.parent()?.className().orEmpty()

        if (looksLikeLogoText(alt)) return false
        if (looksLikeLogoText(className)) return false
        if (looksLikeLogoText(id)) return false
        if (looksLikeLogoText(parentClass)) return false

        val lowerAlt = alt.lowercase(Locale.getDefault())
        val lowerClass = className.lowercase(Locale.getDefault())
        val lowerParentClass = parentClass.lowercase(Locale.getDefault())
        val lowerSrc = src.lowercase(Locale.getDefault())

        if (
            lowerClass.contains("product") ||
            lowerClass.contains("gallery") ||
            lowerParentClass.contains("product") ||
            lowerParentClass.contains("gallery") ||
            lowerSrc.contains("product") ||
            lowerSrc.contains("produs") ||
            lowerSrc.contains("gallery") ||
            lowerSrc.contains("catalog") ||
            lowerAlt.contains("product") ||
            lowerAlt.contains("produs")
        ) {
            return true
        }

        val width = element.attr("width").toIntOrNull() ?: 0
        val height = element.attr("height").toIntOrNull() ?: 0

        return width >= 200 || height >= 200 || (width == 0 && height == 0)
    }

    private fun looksLikeLogoUrl(src: String): Boolean {
        val s = src.lowercase(Locale.getDefault())
        return s.contains("logo") ||
                s.contains("brand") ||
                s.contains("favicon") ||
                s.contains("icon") ||
                s.contains("header") ||
                s.contains("placeholder") ||
                s.contains("watermark")
    }

    private fun looksLikeLogoText(text: String?): Boolean {
        val value = text.orEmpty().lowercase(Locale.getDefault())
        return value.contains("logo") ||
                value.contains("brand") ||
                value.contains("favicon") ||
                value.contains("icon")
    }

    private fun imageScore(element: Element, src: String): Int {
        var score = 0

        val alt = element.attr("alt").lowercase(Locale.getDefault())
        val className = element.className().lowercase(Locale.getDefault())
        val id = element.id().lowercase(Locale.getDefault())
        val parentClass = element.parent()?.className().orEmpty().lowercase(Locale.getDefault())
        val lowerSrc = src.lowercase(Locale.getDefault())

        if (alt.contains("product") || alt.contains("produs")) score += 60
        if (className.contains("product")) score += 50
        if (className.contains("gallery")) score += 40
        if (parentClass.contains("product")) score += 40
        if (parentClass.contains("gallery")) score += 30
        if (id.contains("product")) score += 20
        if (lowerSrc.contains("product")) score += 40
        if (lowerSrc.contains("produs")) score += 40
        if (lowerSrc.contains("gallery")) score += 25
        if (lowerSrc.contains("zoom")) score += 20
        if (lowerSrc.contains("large")) score += 15

        val width = element.attr("width").toIntOrNull() ?: 0
        val height = element.attr("height").toIntOrNull() ?: 0
        score += minOf(width, 1200) / 20
        score += minOf(height, 1200) / 20

        if (looksLikeLogoUrl(src)) score -= 500
        if (looksLikeLogoText(alt)) score -= 500
        if (looksLikeLogoText(className)) score -= 500
        if (looksLikeLogoText(id)) score -= 500
        if (looksLikeLogoText(parentClass)) score -= 500

        return score
    }

    // =========================
    // STOCK
    // =========================

    private fun extractStock(doc: Document): Boolean? {
        val availability = doc.selectFirst("[itemprop=availability]")?.let { it.attr("href") + it.attr("content") }?.lowercase().orEmpty()
        if (availability.contains("outofstock")) return false
        if (availability.contains("instock") || availability.contains("limitedavailability")) return true
        val text = doc.text().lowercase(Locale.getDefault())
        if (text.contains("ultimul produs în stoc") || text.contains("ultimul produs in stoc")) return true

        if (
            text.contains("stoc epuizat") ||
            text.contains("indisponibil") ||
            text.contains("out of stock") ||
            text.contains("unavailable")
        ) {
            return false
        }

        if (
            text.contains("in stoc") ||
            text.contains("în stoc") ||
            text.contains("available") ||
            text.contains("in stock")
        ) {
            return true
        }

        return null
    }

    private fun buildElementContext(element: Element): String {
        return (
                element.outerHtml() + " " +
                        element.parent()?.outerHtml().orEmpty() + " " +
                        element.parent()?.parent()?.outerHtml().orEmpty()
                ).lowercase(Locale.getDefault())
    }

    private data class PriceMatch(
        val amount: Double,
        val currency: String?,
        val score: Int,
        val source: String
    )

    private data class Identity(
        val sku: String? = null,
        val ean: String? = null,
        val mpn: String? = null,
        val brand: String? = null,
        val model: String? = null
    ) {
        fun isEmpty(): Boolean {
            return sku.isNullOrBlank() &&
                    ean.isNullOrBlank() &&
                    mpn.isNullOrBlank() &&
                    brand.isNullOrBlank() &&
                    model.isNullOrBlank()
        }
    }
}
