package com.frankegan.recipe_box

interface Platform {
    val name: String
}

expect fun getPlatform(): Platform