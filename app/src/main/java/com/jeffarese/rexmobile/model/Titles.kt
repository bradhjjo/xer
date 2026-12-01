package com.jeffarese.rexmobile.model

import com.jeffarese.rexmobile.rex.ProgramStatus

/** Drop one leading run of braille cells, but only if separated from the rest of the title. */
internal fun String.withoutTitleSpinner(): String {
    val title = trimStart()
    val rest = title.dropWhile { it in '\u2800'..'\u28FF' }
    return if (rest.length < title.length && (rest.isEmpty() || rest.first().isWhitespace())) {
        rest.trimStart()
    } else this
}

internal val ProgramStatus.displayTitle: String?
    get() = title?.withoutTitleSpinner()?.takeIf(String::isNotBlank)
