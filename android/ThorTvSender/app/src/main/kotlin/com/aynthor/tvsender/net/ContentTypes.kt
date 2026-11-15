package com.aynthor.tvsender.net

object ContentTypes {
    private const val FALLBACK = "application/octet-stream"

    private val byExtension = mapOf(
        "html" to "text/html; charset=utf-8",
        "js" to "application/javascript; charset=utf-8",
        "css" to "text/css; charset=utf-8",
        "json" to "application/json; charset=utf-8",
        "png" to "image/png",
        "ico" to "image/x-icon",
    )

    fun forPath(path: String): String =
        byExtension[path.substringAfterLast('.', "").lowercase()] ?: FALLBACK
}
