package app.chatra.core.model

import org.junit.Assert.*
import org.junit.Test

class MediaGalleryTest {
    @Test fun filtersPartitionFilesAndKeepLinksSeparate() {
        val examples = mapOf(
            "image/JPEG" to MediaKind.Images, "video/mp4" to MediaKind.Videos,
            "application/pdf" to MediaKind.Documents, "text/plain" to MediaKind.Documents,
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document" to MediaKind.Documents,
            "application/zip" to MediaKind.Other, "audio/ogg" to MediaKind.Other,
            "application/octet-stream" to MediaKind.Other, "text/x-chatra-web-link" to MediaKind.Links,
        )
        for ((mime, category) in examples) {
            assertEquals(listOf(category), MediaKind.entries.filter { it != MediaKind.All && it.accepts(mime) })
            assertEquals(category != MediaKind.Links, MediaKind.All.accepts(mime))
        }
    }
}
