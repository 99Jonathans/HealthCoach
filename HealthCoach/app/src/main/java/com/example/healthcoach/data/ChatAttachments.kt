package com.example.healthcoach.data

/**
 * A chat message can carry several local attachments. [Chat.imagePath] stores their absolute paths
 * newline-separated (photos first, then extracted document texts); a single path works as before.
 */
fun splitImagePaths(raw: String?): List<String> =
    raw.orEmpty().split('\n').map { it.trim() }.filter { it.isNotEmpty() }

fun joinImagePaths(paths: List<String>): String? =
    paths.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("\n").ifBlank { null }
