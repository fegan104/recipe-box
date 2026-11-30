package com.frankegan.recipe_box

import com.frankegan.recipe_box.data.local.localDatabase
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf

class MainActivity : ComponentActivity() {
    /** Text shared into the app, waiting to be imported. */
    private val sharedText = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) receive(intent)
        val session = AndroidSavedString(applicationContext, "session")
        val lastBox = AndroidSavedString(applicationContext, "lastBox")
        val database = localDatabase(applicationContext)
        setContent {
            App(
                serverUrl = BuildConfig.SERVER_URL,
                session = session,
                lastBox = lastBox,
                database = database,
                sharedText = sharedText.value,
                onSharedTextUsed = { sharedText.value = null },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receive(intent)
    }

    private fun receive(intent: Intent) {
        if (intent.action == Intent.ACTION_SEND) {
            sharedText.value = intent.getStringExtra(Intent.EXTRA_TEXT)?.let(::shareContent)?.ifBlank { null }
        }
    }
}

/**
 * Browsers often share "Page title https://link"; keep just the link then.
 * Anything else (like copied recipe text) is imported as text.
 */
internal fun shareContent(text: String): String {
    val links = Regex("""https?://\S+""").findAll(text).map { it.value }.toList()
    val rest = text.replace(Regex("""https?://\S+"""), "").trim()
    return if (links.size == 1 && rest.lines().size <= 1) links.single() else text
}
