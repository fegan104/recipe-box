package com.frankegan.recipe_box

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge

/** The emulator reaches your Mac's localhost at 10.0.2.2. */
private const val SERVER_URL = "http://10.0.2.2:8080/"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val sessionStore = AndroidSessionStore(applicationContext)
        setContent {
            App(serverUrl = SERVER_URL, sessionStore = sessionStore)
        }
    }
}
