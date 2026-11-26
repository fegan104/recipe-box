package com.frankegan.recipe_box.ui

import android.print.PrintAttributes
import android.print.PrintManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

@Composable
actual fun rememberPrint(): ((jobName: String, html: String) -> Unit)? {
    val context = LocalContext.current
    // Android needs the WebView kept alive until printing starts.
    val current = remember { arrayOfNulls<WebView>(1) }
    return remember(context) {
        { jobName, html ->
            val webView = WebView(context)
            webView.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String?) {
                    val printManager = context.getSystemService(PrintManager::class.java)
                    printManager.print(jobName, view.createPrintDocumentAdapter(jobName), PrintAttributes.Builder().build())
                    current[0] = null
                }
            }
            webView.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
            current[0] = webView
        }
    }
}
