package app.chatra.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.chatra.MainActivity
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File

/**
 * Zrzuty nowych ekranów (CH065–CH071 i poprawki z 3.12.2026) na danych demo, do przeglądu wizualnego.
 * Uruchamiane tylko z argumentem `capture=true`; zwykły przebieg CI je pomija.
 * Kolejność ma znaczenie: separator „nieprzeczytane” trzeba sfotografować, zanim rozmowa „Mama” zostanie przeczytana.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class NewScreensCaptureTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext

    @Before fun onlyOnRequest() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("capture") == "true")
    }

    @Test fun s01_iconAndInbox() {
        val icon = context.packageManager.getApplicationIcon(context.packageName)
        val bitmap = Bitmap.createBitmap(432, 432, Bitmap.Config.ARGB_8888)
        icon.setBounds(0, 0, 432, 432); icon.draw(Canvas(bitmap))
        save("01_ikona_aplikacji", bitmap)
        screen("S02") { shot("02_skrzynka") }
    }

    @Test fun s02_unreadSeparator() = screen("S02") {
        compose.onNodeWithText("Mama", substring = true).performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("2 nieprzeczytane").fetchSemanticsNodes().isNotEmpty() }
        shot("03_rozmowa_separator_nieprzeczytanych")
    }

    @Test fun s03_inboxGestureAndMenu() = screen("S02") {
        val row = compose.onNodeWithText("Paczka24", substring = true).performScrollTo()
        // Gest przytrzymany w połowie drogi pokazuje akcję pod wierszem.
        row.performTouchInput { down(Offset(left + 60f, center.y)); moveTo(Offset(left + width * 0.45f, center.y)) }
        shot("04_skrzynka_gest_w_prawo")
        row.performTouchInput { moveTo(Offset(left + 70f, center.y)); up() }
        compose.onNodeWithText("Tomek Wiśniewski", substring = true).performScrollTo().performTouchInput { longClick() }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Przenieś do kosza…").fetchSemanticsNodes().isNotEmpty() }
        shot("05_skrzynka_menu_szybkich_dzialan")
    }

    @Test fun s04_peopleSearch() = screen("S02") {
        compose.onNodeWithContentDescription("Szukaj kontaktu, treści lub kodu").performClick()
        compose.onNodeWithContentDescription("Szukaj w rozmowach").performTextInput("ola")
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Osoby i rozmowy", substring = true).fetchSemanticsNodes().isNotEmpty() }
        shot("06_wyszukiwanie_osoby_i_rozmowy")
    }

    @Test fun s05_conversationCollageAndMessageMenu() = screen("S03") {
        compose.waitUntil(5_000) { compose.onAllNodesWithText("4 zdjęcia · oryginał").fetchSemanticsNodes().isNotEmpty() }
        shot("07_rozmowa_kolaz_zalacznikow")
        val messages = compose.onAllNodes(SemanticsMatcher("Działania wiadomości") { it.config.getOrElseNullable(SemanticsActions.OnLongClick) { null }?.label == "Działania wiadomości" })
        messages.onLast().performTouchInput { longClick() }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Kopiuj tekst").fetchSemanticsNodes().isNotEmpty() }
        shot("08_rozmowa_menu_wiadomosci")
    }

    @Test fun s06_detailsMoreAndExport() = screen("S03") {
        compose.onNodeWithContentDescription("Szczegóły rozmowy").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Wspólne media").fetchSemanticsNodes().isNotEmpty() }
        shot("09_szczegoly_rozmowy")
        compose.onNodeWithText("Więcej").performScrollTo()
        shot("10_szczegoly_rozmowy_dol")
        compose.onNodeWithText("Więcej").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Eksportuj rozmowę…").fetchSemanticsNodes().isNotEmpty() }
        shot("11_szczegoly_menu_wiecej")
        compose.onNodeWithText("Eksportuj rozmowę…").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Ostatnie 30 dni").fetchSemanticsNodes().isNotEmpty() }
        shot("12_eksport_zakres")
    }

    @Test fun s07_sharedMediaAndPreview() = screen("S03") {
        compose.onNodeWithContentDescription("Szczegóły rozmowy").performClick()
        compose.onNodeWithText("Wspólne media").performScrollTo().performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Zdjęcia · 4").fetchSemanticsNodes().size == 1 }
        shot("13_wspolne_media")
        compose.onNodeWithContentDescription("Zdjęcie 2").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("2 z 4").fetchSemanticsNodes().size == 1 }
        shot("14_podglad_karuzela")
        val carousel = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription))
        // Ściąganie w dół zatrzymane przed progiem zamknięcia: sąsiednie zdjęcia rozkładają się płasko.
        carousel.performTouchInput { down(center); moveTo(Offset(center.x, center.y + 40.dp.toPx())); moveTo(Offset(center.x, center.y + 70.dp.toPx())) }
        shot("15_podglad_sciaganie_w_dol")
        carousel.performTouchInput { moveTo(center); up() }
        compose.waitUntil(5_000) { carousel.fetchSemanticsNode().config[SemanticsProperties.StateDescription] == "Karuzela" }
        carousel.performTouchInput { click(center) }
        compose.waitUntil(5_000) { carousel.fetchSemanticsNode().config[SemanticsProperties.StateDescription] == "Powiększone" }
        shot("16_podglad_powiekszenie")
    }

    @Test fun s08_threadAppearance() = screen("S03") {
        compose.onNodeWithContentDescription("Szczegóły rozmowy").performClick()
        compose.onNodeWithText("Wygląd tej rozmowy").performScrollTo().performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Wygląd rozmowy").fetchSemanticsNodes().isNotEmpty() }
        shot("17_wyglad_rozmowy")
        compose.onNodeWithText("Przywróć wygląd globalny tej rozmowy").performScrollTo()
        shot("18_wyglad_rozmowy_dol")
    }

    private fun screen(id: String, block: () -> Unit) {
        val intent = Intent(context, MainActivity::class.java).putExtra("screen", id).putExtra("frame", false)
        ActivityScenario.launch<MainActivity>(intent).use { compose.waitForIdle(); block() }
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        Thread.sleep(700)
        save(name, requireNotNull(instrumentation.uiAutomation.takeScreenshot()) { "Brak zrzutu $name" })
    }

    private fun save(name: String, bitmap: Bitmap) {
        val dir = requireNotNull(context.getExternalFilesDir("screens")).apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
