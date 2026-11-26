@file:OptIn(ExperimentalWasmJsInterop::class)

package com.frankegan.recipe_box.ui

import androidx.compose.runtime.Composable

/**
 * Loads the page into a hidden frame and prints that, so pop-up blockers never get
 * in the way. "Save as PDF" is one of the browser's printers.
 */
private fun printHtml(html: String): Unit = js(
    """(() => {
        const frame = document.createElement('iframe');
        frame.style.position = 'fixed';
        frame.style.width = '0';
        frame.style.height = '0';
        frame.style.border = '0';
        frame.onload = () => {
            frame.contentWindow.focus();
            frame.contentWindow.print();
            setTimeout(() => frame.remove(), 60000);
        };
        frame.srcdoc = html;
        document.body.appendChild(frame);
    })()"""
)

@Composable
actual fun rememberPrint(): ((jobName: String, html: String) -> Unit)? = { _, html -> printHtml(html) }
