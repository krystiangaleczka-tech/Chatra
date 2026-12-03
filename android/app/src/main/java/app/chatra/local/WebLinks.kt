package app.chatra.local

import android.net.Uri
import android.text.SpannableString
import android.text.style.URLSpan
import android.text.util.Linkify
import app.chatra.core.model.*
import java.security.MessageDigest

/** Link metadata is local. The gallery never fetches web pages or remote thumbnails. */
internal fun webLinks(body: String, key: String, source: MessageRef, transport: Transport): List<GalleryItem> {
    val text = SpannableString(body)
    Linkify.addLinks(text, Linkify.WEB_URLS)
    return text.getSpans(0, text.length, URLSpan::class.java).map { it.url }.distinct().mapNotNull { url ->
        val uri = Uri.parse(url)
        if (uri.scheme?.lowercase() !in setOf("http", "https") || uri.host.isNullOrBlank()) return@mapNotNull null
        val hash = MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }
        GalleryItem(AttachmentId("$key:$hash"), source, "text/x-chatra-web-link", url, url, transport)
    }
}
