package com.frankegan.recipe_box.model

import kotlinx.serialization.Serializable

/** Where a shopping-list item is in the store. In the order most stores are laid out, so the list follows your walk. */
@Serializable
enum class Aisle(val label: String, val description: String) {
    PRODUCE("Produce", "Fresh fruit, vegetables and herbs."),
    BAKERY("Bakery", "Bread, rolls, tortillas, bagels and baked goods."),
    MEAT("Meat & seafood", "Fresh meat, poultry, fish and seafood."),
    DAIRY("Dairy & eggs", "Milk, butter, cheese, yogurt, cream and eggs."),
    PANTRY("Pantry", "Dry and shelf-stable food: flour, sugar, rice, pasta, canned goods, spices, oils, sauces and snacks."),
    FROZEN("Frozen", "Frozen food and ice cream."),
    DRINKS("Drinks", "Coffee, tea, juice, soda, water, beer and wine."),
    HOUSEHOLD("Household", "Things that aren't food: cleaning supplies, paper goods, toiletries."),
    OTHER("Other", "Anything that doesn't clearly fit another aisle."),
}

private val measures = setOf(
    "cup", "cups", "c", "tbsp", "tbsps", "tablespoon", "tablespoons", "tsp", "tsps", "teaspoon", "teaspoons",
    "oz", "ounce", "ounces", "lb", "lbs", "pound", "pounds", "g", "gram", "grams", "kg", "ml", "l", "liter", "liters",
    "litre", "litres", "qt", "quart", "quarts", "pt", "pint", "pints", "gal", "gallon", "gallons",
    "can", "cans", "jar", "jars", "bottle", "bottles", "box", "boxes", "bag", "bags", "package", "packages", "pkg",
    "bunch", "bunches", "head", "heads", "clove", "cloves", "pinch", "dash", "slice", "slices", "stick", "sticks",
    "dozen", "large", "medium", "small", "of", "a", "an", "x",
)

/**
 * What a shopping-list line is, for remembering its aisle: "1 ½ cups flour" and "2 lb Flour" are both "flour".
 * Drops amounts, measures and anything in parentheses or after a comma.
 */
fun aisleKey(text: String): String {
    val words = text.lowercase()
        .replace(Regex("\\(.*?\\)"), " ")
        .substringBefore(',')
        .split(Regex("[^\\p{L}]+"))
        .filter { it.isNotEmpty() }
    val rest = words.dropWhile { it in measures }
    return (rest.ifEmpty { words }).joinToString(" ").take(100)
}
