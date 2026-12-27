package com.example.healthcoach.data

/** At most this many attachments (photos + files together) can be sent with one chat message. */
const val MAX_CHAT_ATTACHMENTS = 10

/** Maximum extracted characters taken from one attached document. */
const val ATTACHMENT_PER_DOC_CHARS = 12_000

/** Maximum extracted characters across all attached documents of one message (total request budget). */
const val ATTACHMENT_TOTAL_CHARS = 24_000

/**
 * A chat message can carry several local attachments. [Chat.imagePath] stores their absolute paths
 * newline-separated (photos first, then extracted document texts); a single path works as before.
 */
fun splitImagePaths(raw: String?): List<String> =
    raw.orEmpty().split('\n').map { it.trim() }.filter { it.isNotEmpty() }

fun joinImagePaths(paths: List<String>): String? =
    paths.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("\n").ifBlank { null }

/** Short localized number for the attachment budget hint (e.g. "24.000" in German). */
fun attachmentBudgetLabel(chars: Int = ATTACHMENT_TOTAL_CHARS): String = "%,d".format(chars)

/** True when a list of picked attachments exceeds the per-message limit. */
fun exceedsAttachmentLimit(count: Int): Boolean = count > MAX_CHAT_ATTACHMENTS
