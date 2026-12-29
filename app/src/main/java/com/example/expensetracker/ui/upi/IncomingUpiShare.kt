package com.example.expensetracker.ui.upi

import android.content.Intent
import android.content.ContentResolver
import android.net.Uri
import androidx.core.os.BundleCompat
import java.util.Locale

data class IncomingUpiShare(
    val id: Long,
    val imageUri: Uri? = null,
    val text: String? = null,
)

fun Intent.toIncomingUpiShare(id: Long, contentResolver: ContentResolver): IncomingUpiShare? {
    if (action != Intent.ACTION_SEND) return null
    val declaredType = type?.lowercase(Locale.ROOT) ?: return null
    val candidateUris = sharedUrisOrEmpty()
    val imageUri = candidateUris.firstOrNull { uri ->
        uri.scheme.equals("content", ignoreCase = true) &&
            runCatching { contentResolver.getType(uri)?.startsWith("image/", ignoreCase = true) == true }
                .getOrDefault(false)
    }
    if (imageUri != null) return IncomingUpiShare(id = id, imageUri = imageUri)

    if (declaredType.startsWith("image/")) {
        val uri = candidateUris.firstOrNull { it.scheme.equals("content", ignoreCase = true) } ?: return null
        return IncomingUpiShare(id = id, imageUri = uri)
    }

    if (declaredType != "text/plain") return null
    val sharedText = runCatching { extras?.getCharSequence(Intent.EXTRA_TEXT) }
        .getOrNull()
        ?.toString()
        ?.take(MAX_SHARED_TEXT_LENGTH)
        ?.takeIf(String::isNotBlank)
        ?: return null
    return IncomingUpiShare(id = id, text = sharedText)
}

private fun Intent.sharedUrisOrEmpty(): List<Uri> {
    val extra = runCatching {
        extras?.let { BundleCompat.getParcelable(it, Intent.EXTRA_STREAM, Uri::class.java) }
    }.getOrNull()
    val clip = clipData ?: return listOfNotNull(extra)
    if (clip.itemCount !in 1..MAX_CLIP_ITEMS) return listOfNotNull(extra)
    return (listOfNotNull(extra) + (0 until clip.itemCount)
        .asSequence()
        .mapNotNull { index -> runCatching { clip.getItemAt(index).uri }.getOrNull() }
        .toList()).distinct()
}

private const val MAX_SHARED_TEXT_LENGTH = 20_000
private const val MAX_CLIP_ITEMS = 8