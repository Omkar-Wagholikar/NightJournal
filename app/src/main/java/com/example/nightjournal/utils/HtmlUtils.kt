package com.example.nightjournal.utils

import android.text.Html

/**
 * Converts an HTML string to plain text.
 *   - <br> / <br/> → newline
 *   - </p>          → blank line
 *   - All other tags stripped, entities decoded (&amp; → &, &nbsp; → space, etc.)
 * Returns the original string unchanged if no '<' is found (fast path).
 */
fun String.htmlToText(): String {
    if (!contains('<')) return this
    val prepared = this
        .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("</p\\s*>",   RegexOption.IGNORE_CASE), "\n\n")
    return Html.fromHtml(prepared, Html.FROM_HTML_MODE_LEGACY)
        .toString()
        .replace(Regex("\n{3,}"), "\n\n")
        .trim()
}
