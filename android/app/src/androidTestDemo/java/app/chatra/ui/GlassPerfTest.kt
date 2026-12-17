package app.chatra.ui

import android.content.Intent
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.chatra.ChatraApplication
import app.chatra.MainActivity
import app.chatra.core.designsystem.glass.liquidGlassSupported
import app.chatra.core.model.AppearancePrefs
import app.chatra.core.model.LiquidGlassPrefs
import app.chatra.core.model.ThemeMode
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Pomiar klatek przy przewijaniu (Liquid Glass wyłączone, jasne, ciemne) na skrzynce i w rozmowie.
 * Bez reguły Compose: klatki idą w czasie rzeczywistym. Wynik (`dumpsys gfxinfo`) trafia do pliku
 * `glass_perf.txt` obok zrzutów. Uruchamiane tylko z argumentem `perf=true`.
 */
@RunWith(AndroidJUnit4::class)
class GlassPerfTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val pkg get() = context.packageName

    @Before fun onlyOnRequest() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("perf") == "true")
    }

    @Test fun scrolling() {
        val store = (context.applicationContext as ChatraApplication).container(false).appearance
        val original = store.value.value
        val report = StringBuilder()
        val variants = buildList<Pair<String, (AppearancePrefs) -> AppearancePrefs>> {
            add("zwykle szklo, jasny" to { it.copy(mode = ThemeMode.Light, liquid = LiquidGlassPrefs(enabled = false)) })
            if (liquidGlassSupported()) {
                add("Liquid Glass, jasny" to { it.copy(mode = ThemeMode.Light, liquid = LiquidGlassPrefs(enabled = true)) })
                add("Liquid Glass, ciemny" to { it.copy(mode = ThemeMode.Dark, liquid = LiquidGlassPrefs(enabled = true)) })
            }
        }
        try {
            for ((name, change) in variants) {
                runBlocking { store.update { change(original) } }
                for (screen in listOf("S02", "S03")) {
                    val intent = Intent(context, MainActivity::class.java).putExtra("screen", screen).putExtra("frame", false)
                    ActivityScenario.launch<MainActivity>(intent).use {
                        Thread.sleep(4_000)
                        shell("dumpsys gfxinfo $pkg reset")
                        // Przewijanie palcem: w skrzynce lista w dół i z powrotem, w rozmowie historia w górę i w dół.
                        repeat(3) {
                            shell("input swipe 540 1700 540 700 700")
                            shell("input swipe 540 700 540 1700 700")
                        }
                        Thread.sleep(500)
                        report.append("== $name · $screen ==\n").append(summary(shell("dumpsys gfxinfo $pkg"))).append('\n')
                    }
                }
            }
        } finally {
            runBlocking { store.update { original } }
            val dir = requireNotNull(context.getExternalFilesDir("screens")).apply { mkdirs() }
            File(dir, "glass_perf.txt").writeText(report.toString())
        }
    }

    private fun summary(gfx: String): String = gfx.lines().map { it.trim() }.filter { line ->
        listOf("Total frames rendered", "Janky frames", "50th percentile", "90th percentile", "95th percentile", "99th percentile",
            "50th gpu percentile", "90th gpu percentile", "95th gpu percentile", "99th gpu percentile", "Slow UI thread", "Frame deadline missed",
        ).any { line.startsWith(it) && !line.contains("legacy") }
    }.distinct().joinToString("\n")

    private fun shell(command: String): String {
        val pfd = instrumentation.uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes().decodeToString() }
    }
}
