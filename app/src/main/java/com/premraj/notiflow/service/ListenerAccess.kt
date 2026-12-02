package com.premraj.notiflow.service

/** Matches both full and Android's abbreviated flattened component names. */
internal fun containsEnabledListener(flat: String?, packageName: String, className: String): Boolean {
    val full = "$packageName/$className"
    val short = if (className.startsWith("$packageName.")) {
        "$packageName/${className.removePrefix(packageName)}"
    } else {
        full
    }
    return flat?.split(':')?.any { it == full || it == short } == true
}
