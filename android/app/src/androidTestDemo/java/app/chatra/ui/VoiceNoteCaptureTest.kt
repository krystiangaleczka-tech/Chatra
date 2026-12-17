package app.chatra.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.ParcelFileDescriptor
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.chatra.MainActivity
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.concurrent.thread

/**
 * Głosówka na prawdziwym zegarze i prawdziwym dotyku: palec przytrzymany na pustym polu nagrywa z mikrofonu
 * emulatora, puszczenie wkłada nagranie do szkicu, Wyślij do rozmowy, a odtwarzacz w dymku gra. Bez reguły
 * Compose, bo pulsująca kropka nagrywania i postęp odtwarzania to ciągła animacja, na której jej
 * `waitForIdle()` nigdy się nie kończy. Elementy znajduje przez drzewo dostępności. Tylko z `capture=true`.
 */
@RunWith(AndroidJUnit4::class)
class VoiceNoteCaptureTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext

    @Before fun onlyOnRequest() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("capture") == "true")
    }

    @Test fun recordSendAndPlay() {
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, android.Manifest.permission.RECORD_AUDIO)
        // Rozmowa bez szkicu: pole jest puste od razu, więc nie trzeba go czyścić (to wysuwało klawiaturę).
        val intent = Intent(context, MainActivity::class.java).putExtra("screen", "S02").putExtra("frame", false)
        ActivityScenario.launch<MainActivity>(intent).use {
            tap(waitFor("Kasia Zielińska"))
            val center = settledBounds("Wiadomość SMS do Kasia").let { it.centerX() to it.centerY() }
            val finger = thread { shell("input swipe ${center.first} ${center.second} ${center.first} ${center.second} 3500") }
            Thread.sleep(2_600)
            shot("30_glosowka_nagrywanie")
            finger.join()
            waitFor("Usuń głosówkę")
            Thread.sleep(1_500)
            shot("31_glosowka_w_szkicu")
            tap(waitFor("Wyślij"))
            waitUntil { find("Usuń głosówkę").isEmpty() && find("Odtwórz głosówkę").isNotEmpty() }
            Thread.sleep(1_500)
            shot("32_glosowka_w_rozmowie")
            tap(find("Odtwórz głosówkę").maxBy { bounds(it).top })
            Thread.sleep(900)
            shot("33_glosowka_odtwarzanie")
        }
    }

    private fun find(description: String): List<AccessibilityNodeInfo> {
        val root = instrumentation.uiAutomation.rootInActiveWindow ?: return emptyList()
        val found = mutableListOf<AccessibilityNodeInfo>()
        fun walk(node: AccessibilityNodeInfo) {
            if (node.contentDescription?.toString()?.startsWith(description) == true || node.text?.toString() == description) found += node
            for (i in 0 until node.childCount) node.getChild(i)?.let(::walk)
        }
        walk(root)
        return found
    }

    private fun waitFor(description: String): AccessibilityNodeInfo {
        var node: AccessibilityNodeInfo? = null
        waitUntil { node = find(description).firstOrNull(); node != null }
        return requireNotNull(node)
    }

    private fun waitUntil(timeout: Long = 10_000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + timeout
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "Nie doczekano się stanu ekranu." }
            Thread.sleep(200)
        }
    }

    private fun bounds(node: AccessibilityNodeInfo) = Rect().also(node::getBoundsInScreen)

    /** Położenie elementu, gdy przestało się zmieniać (pasek wraca na dół po schowaniu klawiatury). */
    private fun settledBounds(description: String): Rect {
        var last = bounds(waitFor(description))
        waitUntil {
            Thread.sleep(500)
            val now = bounds(waitFor(description))
            (now == last).also { last = now }
        }
        return last
    }

    private fun tap(node: AccessibilityNodeInfo) {
        val r = bounds(node)
        shell("input tap ${r.centerX()} ${r.centerY()}")
    }

    private fun shot(name: String) {
        var bitmap: Bitmap? = null
        repeat(5) { if (bitmap == null) bitmap = instrumentation.uiAutomation.takeScreenshot() ?: null.also { Thread.sleep(1_000) } }
        val dir = requireNotNull(context.getExternalFilesDir("screens")).apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { requireNotNull(bitmap) { "Brak zrzutu $name" }.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun shell(command: String): String {
        val pfd = instrumentation.uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes().decodeToString() }
    }
}
