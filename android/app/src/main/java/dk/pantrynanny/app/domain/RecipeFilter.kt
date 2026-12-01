package dk.pantrynanny.app.domain

import java.text.Normalizer

/** Live filtering and paging for the recipe list ("Hvad kan vi lave?"). */
object RecipeFilter {
    const val PAGE_SIZE = 20

    private val marks = Regex("\\p{M}+")

    private fun fold(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(marks, "")

    /** Every word of [query] must appear in one of [fields]; `#tag` is the same as `tag`. */
    fun matches(query: String, fields: List<String>): Boolean {
        val words = fold(query).split(Regex("\\s+")).map { it.removePrefix("#") }.filter { it.isNotEmpty() }
        if (words.isEmpty()) return true
        val hay = fold(fields.joinToString("\n"))
        return words.all { hay.contains(it) }
    }

    /**
     * Pro-inflammatory ingredients that disqualify a recipe even when Mealie tags it anti-inflammatory:
     * cream, added sugar/syrup, processed meat, white flour, margarine. "sukkerærter", "sugar snap" and
     * similar are not sugar. Keep in sync with web recipeSearch.ts.
     */
    private val notAntiInflammatory = Regex(
        listOf(
            "fløde", "cream", "creme fraiche", "smetana", "mascarpone",
            "sukker(?!ært|fri|majs)", "(?<![a-zæøå])sugar(?! ?snap|-free| free)", "flormelis", "(?<![a-zæøå])farin(?![a-zæøå])",
            "sirup", "syrup", "karamel", "caramel", "glukose", "marshmallow",
            "bacon", "pølse", "sausage", "salami", "pepperoni", "chorizo", "flæsk", "hot ?dog",
            "hvedemel", "(?<![a-zæøå])mel(?![a-zæøå])", "(?:all-purpose|plain|white|wheat) flour",
            "margarine",
        ).joinToString("|"),
    )

    /**
     * Tagged anti-inflammatory (Mealie's "Anti-Inflammatory"; spelling and dashes do not matter) and none of
     * [ingredients] (or the [title]) is clearly pro-inflammatory.
     */
    fun isAntiInflammatory(tags: List<String>, ingredients: List<String> = emptyList(), title: String = ""): Boolean =
        tags.any { fold(it).replace(Regex("[^a-z]"), "") in setOf("antiinflammatory", "antiinflammatorisk") } &&
            (ingredients + title).none { notAntiInflammatory.containsMatchIn(fold(it)) }

    /** Tagged high-protein ("high-protein", set by the protein agent over MCP; "Proteinrig" too). */
    fun isHighProtein(tags: List<String>): Boolean =
        tags.any { fold(it).replace(Regex("[^a-z]"), "") in setOf("highprotein", "proteinrig", "proteinrich") }

    fun pageCount(size: Int, pageSize: Int = PAGE_SIZE) = maxOf(1, (size + pageSize - 1) / pageSize)

    /** The 0-based [page] (clamped) of [items]. */
    fun <T> page(items: List<T>, page: Int, pageSize: Int = PAGE_SIZE): List<T> {
        val p = page.coerceIn(0, pageCount(items.size, pageSize) - 1)
        return items.drop(p * pageSize).take(pageSize)
    }
}
