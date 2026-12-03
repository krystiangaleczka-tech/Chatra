package app.chatra.ui.common

import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

/**
 * Spokojniejsze przewijanie po rzucie palcem: prędkość startowa ×0,8 (ok. 30 % krótszy rzut),
 * ta sama krzywa wyhamowania co w systemie. Uwaga właściciela z 3.12.2026: przewijanie było za szybkie.
 */
const val FlingVelocityScale = 0.8f

@Composable
fun rememberChatraFling(): FlingBehavior {
    val base = ScrollableDefaults.flingBehavior()
    return remember(base) {
        object : FlingBehavior {
            override suspend fun ScrollScope.performFling(initialVelocity: Float): Float =
                with(base) { performFling(initialVelocity * FlingVelocityScale) }
        }
    }
}
