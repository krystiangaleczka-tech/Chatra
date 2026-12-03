package app.chatra.ui.common

import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap

/**
 * Wspólna pamięć zdekodowanych miniatur i podglądów (uwaga właściciela 3.12.2026: lag po wyjściu
 * z podglądu). Ekran, do którego wracamy, pokazuje obrazy od razu zamiast dekodować je ponownie.
 * Limit: 1/8 pamięci procesu; klucz zawiera rozmiar docelowy, więc miniatura i pełny podgląd są osobno.
 */
object ImageCache {
    private val cache = object : LruCache<String, ImageBitmap>((Runtime.getRuntime().maxMemory() / 8).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.asAndroidBitmap().allocationByteCount
    }

    fun key(uri: String, maxSide: Int) = "$maxSide#$uri"
    fun get(uri: String, maxSide: Int): ImageBitmap? = cache.get(key(uri, maxSide))
    fun put(uri: String, maxSide: Int, bitmap: ImageBitmap) { cache.put(key(uri, maxSide), bitmap) }
}
