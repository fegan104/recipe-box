package com.frankegan.recipe_box.ui

import com.frankegan.recipe_box.model.RecipeContent
import com.frankegan.recipe_box.model.displayText
import com.frankegan.recipe_box.model.scaledBy

/**
 * A self-contained, printer-friendly HTML page for a recipe, scaled to [servings].
 * Every platform prints this same page, so a printed recipe looks the same everywhere.
 */
fun printPage(recipe: RecipeContent, servings: Int = recipe.servings): String {
    val factor = servings.toDouble() / recipe.servings
    val meta = listOfNotNull(
        if (servings == recipe.servings) "Serves $servings" else "Serves $servings (scaled from ${recipe.servings})",
        recipe.prepMinutes?.let { "Prep ${formatMinutes(it)}" },
        recipe.cookMinutes?.let { "Cook ${formatMinutes(it)}" },
    ).joinToString(" · ")
    return buildString {
        append("""<!doctype html><html><head><meta charset="utf-8">""")
        append("<title>${escape(recipe.title)}</title><style>$STYLE</style></head><body>")
        append("<h1>${escape(recipe.title)}</h1>")
        recipe.description?.let { append("<p class=\"description\">${escape(it)}</p>") }
        append("<p class=\"meta\">${escape(meta)}</p>")
        if (recipe.ingredients.isNotEmpty()) {
            append("<h2>Ingredients</h2><ul>")
            recipe.ingredients.forEach { append("<li>${escape(it.scaledBy(factor).displayText())}</li>") }
            append("</ul>")
        }
        if (recipe.steps.isNotEmpty()) {
            append("<h2>Steps</h2><ol>")
            recipe.steps.forEach { append("<li>${escape(it)}</li>") }
            append("</ol>")
        }
        recipe.sourceUrl?.let { append("<p class=\"source\">${escape(it)}</p>") }
        append("</body></html>")
    }
}

private fun escape(text: String): String = buildString {
    text.forEach {
        when (it) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '"' -> append("&quot;")
            else -> append(it)
        }
    }
}

private val STYLE = """
    @page { margin: 18mm; }
    body { font-family: Georgia, 'Times New Roman', serif; color: #111; line-height: 1.45; font-size: 12pt; }
    h1 { font-size: 22pt; margin: 0 0 6pt; }
    h2 { font-size: 14pt; margin: 18pt 0 6pt; border-bottom: 1px solid #999; padding-bottom: 2pt; }
    .description { font-style: italic; margin: 0 0 6pt; }
    .meta { color: #444; margin: 0; }
    ul, ol { padding-left: 20pt; margin: 0; }
    li { margin: 3pt 0; break-inside: avoid; }
    .source { color: #666; font-size: 9pt; margin-top: 24pt; word-break: break-all; }
""".trimIndent()
