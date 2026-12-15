package com.naanstop.kriyanta.core

/*
 * Product matching, shared by the catalogue connector and the local extractor. Port of app/src/data/catalog.ts.
 */

/** Word-level synonyms: Hinglish colours and the many spellings of "T-shirt". */
private val WORD_SYNONYMS = mapOf(
    "kaali" to "black", "kaala" to "black", "kali" to "black", "kala" to "black", "kaale" to "black",
    "neeli" to "blue", "neela" to "blue", "nili" to "blue", "nila" to "blue", "neele" to "blue",
    "safed" to "white", "safaid" to "white",
    "tee" to "tshirt", "tees" to "tshirt", "tshirt" to "tshirt", "tshirts" to "tshirt", "shirt" to "tshirt", "shirts" to "tshirt",
    "hoodies" to "hoodie", "hoody" to "hoodie", "sweatshirt" to "hoodie", "sweatshirts" to "hoodie",
    "jackets" to "jacket", "caps" to "cap", "topi" to "cap", "hats" to "cap", "hat" to "cap",
)

private val TSHIRT = Regex("t[\\s-]?shirts?")
private val NOT_WORD = Regex("[^a-z\\p{IsDevanagari}\\s]")
private val SPACES = Regex("\\s+")

/** Lowercase, join "t shirt"/"t-shirt", map synonyms. Returns the canonical tokens. */
fun productTokens(text: String): List<String> {
    val cleaned = text.lowercase().replace(TSHIRT, "tshirt").replace(NOT_WORD, " ")
    return cleaned.split(SPACES).filter { it.isNotEmpty() }.map { WORD_SYNONYMS[it] ?: it }
}

/** Tokens that name a kind of product. A match must agree on the kind. */
private val KIND_TOKENS = setOf("tshirt", "hoodie", "jacket", "cap")

data class ProductMatch(val item: CatalogItem, val score: Double)

/**
 * Fuzzy match free text against the catalogue. Returns every item whose product kind appears in the text,
 * best first. Score = share of the item's name tokens present in the text.
 */
fun matchProducts(text: String, catalog: List<CatalogItem>): List<ProductMatch> {
    val words = productTokens(text).toSet()
    val matches = mutableListOf<ProductMatch>()
    for (item in catalog) {
        var best = 0.0
        for (tokens in (listOf(item.name) + item.aliases).map(::productTokens)) {
            val kind = tokens.firstOrNull { it in KIND_TOKENS }
            if (kind != null && kind !in words) continue
            if (tokens.isEmpty()) continue
            val hits = tokens.count { it in words }
            best = maxOf(best, hits.toDouble() / tokens.size)
        }
        if (best > 0) matches.add(ProductMatch(item, best))
    }
    return matches.sortedByDescending { it.score }
}

/** The single unambiguous match, or null if none / several equally good. */
fun matchProduct(text: String, catalog: List<CatalogItem>): CatalogItem? {
    val m = matchProducts(text, catalog)
    val first = m.getOrNull(0) ?: return null
    if (first.score < 0.99) return null
    val second = m.getOrNull(1)
    if (second != null && second.score >= first.score) return null
    return first.item
}
