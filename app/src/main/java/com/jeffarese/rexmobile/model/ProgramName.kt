package com.jeffarese.rexmobile.model

/** The program a block runs, for picking its icon. */
fun programOf(meta: BlockMeta?): String {
    if (meta == null) return ""
    val app = meta.app?.lowercase()
    if (app != null && app.isNotBlank()) return app
    val argv0 = meta.argv0?.substringAfterLast('/')?.removePrefix("-")?.lowercase()
    val proc = meta.process?.lowercase().orEmpty()
    // A wrapper such as a shim often runs with the real program's name in argv0.
    return if (!argv0.isNullOrBlank() && argv0 != proc && proc !in SHELLS) argv0 else proc
}

internal val SHELLS = setOf(
    "zsh", "bash", "fish", "sh", "ash", "nu", "nushell", "dash", "ksh", "tcsh", "login", "pwsh", "powershell", "elvish", "xonsh", "cmd",
)
