package app.chatra.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.activity.compose.setContent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.chatra.ChatraApplication
import app.chatra.MainActivity
import app.chatra.core.designsystem.glass.liquidGlassSupported
import app.chatra.core.model.LiquidGlassPrefs
import app.chatra.core.model.ThemeMode
import app.chatra.navigation.Navigator
import app.chatra.navigation.Route
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import kotlinx.coroutines.runBlocking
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

    @Test fun s04_peopleSearch() {
        val intent = Intent(context, MainActivity::class.java).putExtra("screen", "S02").putExtra("frame", false)
        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            // Wyszukiwanie otwarte od razu z zapytaniem, jak po wpisaniu „ola” w polu skrzynki.
            scenario.onActivity { activity ->
                val container = (activity.application as ChatraApplication).container(false)
                val navigator = Navigator(initialStack = listOf(Route.Inbox, Route.Search("ola")))
                activity.setContent { ProvideChrome(false) { ChatraApp(container, navigator, {}) } }
            }
            runCatching { compose.waitUntil(10_000) { compose.onAllNodesWithText("Osoby i rozmowy", substring = true).fetchSemanticsNodes().isNotEmpty() } }
            shot("06_wyszukiwanie_osoby_i_rozmowy")
        }
    }

    @Test fun s05_conversationCollageAndMessageMenu() = screen("S03") {
        // Rozmowa, karta SIM i szkic wczytują się po pierwszej klatce: czekamy na wszystkie trzy.
        compose.waitUntil(10_000) {
            listOf("4 zdjęcia · oryginał", "SIM 1", "Jasne, wyślę w oryginale.").all { text -> compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
        }
        Thread.sleep(1_500)
        shot("07_rozmowa_kolaz_zalacznikow")
        compose.onNodeWithText("Jasne, wyślę w oryginale.").performTouchInput { longClick() }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Kopiuj tekst").fetchSemanticsNodes().isNotEmpty() }
        shot("08_rozmowa_menu_wiadomosci")
    }

    @Test fun s06_detailsQuickActionsAndRows() = screen("S03") {
        compose.onNodeWithContentDescription("Szczegóły rozmowy").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Wspólne media").fetchSemanticsNodes().isNotEmpty() }
        shot("09_szczegoly_rozmowy")
        compose.onNodeWithText("Wycisz").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Wycisz na godzinę").fetchSemanticsNodes().isNotEmpty() }
        shot("10_szczegoly_menu_wycisz")
        androidx.test.espresso.Espresso.pressBack()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Wycisz na godzinę").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithText("Przenieś do kosza…").performScrollTo()
        shot("11_szczegoly_dol")
    }

    @Test fun s07_sharedMediaAndPreview() = screen("S03") {
        compose.onNodeWithContentDescription("Szczegóły rozmowy").performClick()
        compose.onNodeWithText("Wspólne media").performScrollTo().performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Zdjęcia · 4").fetchSemanticsNodes().size == 1 }
        shot("12_wspolne_media")
        compose.onNodeWithContentDescription("Zdjęcie 2").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("2 z 4").fetchSemanticsNodes().size == 1 }
        shot("13_podglad_karuzela")
        val carousel = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription))
        // Ściąganie w dół zatrzymane przed progiem zamknięcia: sąsiednie zdjęcia rozkładają się płasko.
        carousel.performTouchInput { down(center); moveTo(Offset(center.x, center.y + 40.dp.toPx())); moveTo(Offset(center.x, center.y + 70.dp.toPx())) }
        shot("14_podglad_sciaganie_w_dol")
        carousel.performTouchInput { moveTo(center); up() }
        compose.waitUntil(5_000) { carousel.fetchSemanticsNode().config[SemanticsProperties.StateDescription] == "Karuzela" }
        carousel.performTouchInput { click(center) }
        compose.waitUntil(5_000) { carousel.fetchSemanticsNode().config[SemanticsProperties.StateDescription] == "Powiększone" }
        shot("15_podglad_powiekszenie")
    }

    @Test fun s08_threadAppearance() = screen("S03") {
        compose.onNodeWithContentDescription("Szczegóły rozmowy").performClick()
        compose.onNodeWithText("Wygląd tej rozmowy").performScrollTo().performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Wygląd rozmowy").fetchSemanticsNodes().isNotEmpty() }
        shot("16_wyglad_rozmowy")
        compose.onNode(hasText("Śliwkowy") and hasAnyAncestor(hasContentDescription("Akcent rozmowy"))).performScrollTo().performClick()
        compose.onNode(hasText("Różowe") and hasAnyAncestor(hasContentDescription("Tło rozmowy"))).performScrollTo().performClick()
        compose.onNode(hasText("Zaokrąglone") and hasAnyAncestor(hasContentDescription("Dymki rozmowy"))).performScrollTo()
        shot("17_wyglad_rozmowy_wybor")
        compose.onNodeWithText("Przywróć wygląd globalny tej rozmowy").performScrollTo()
        shot("18_wyglad_rozmowy_dol")
        compose.onNodeWithText("Przywróć wygląd globalny tej rozmowy").performClick()
    }

    /** Liquid Glass (test): podgląd na trzech wzorach, suwaki, skrzynka i rozmowa. */
    @Test fun s09_liquidGlass() {
        assumeTrue(liquidGlassSupported())
        val store = (context.applicationContext as ChatraApplication).container(false).appearance
        val original = store.value.value
        try {
            runBlocking { store.update { it.copy(liquid = LiquidGlassPrefs(enabled = true)) } }
            screen("S02") { shot("23_liquid_glass_skrzynka", settle = 4_000) }
            screen("S03") {
                // Rozmowa, karta SIM i szkic wczytują się po pierwszej klatce, jak w s05.
                compose.waitUntil(10_000) {
                    listOf("4 zdjęcia · oryginał", "SIM 1", "Jasne, wyślę w oryginale.").all { text -> compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
                }
                shot("24_liquid_glass_rozmowa", settle = 4_000)
            }
            screen("S09") {
                compose.onNodeWithText("Przesuń soczewkę po wzorze", substring = true).performScrollTo()
                shot("19_liquid_glass_tapeta")
                val preview = compose.onNodeWithContentDescription("Podgląd szkła")
                preview.performSemanticsAction(SemanticsActions.OnClick)
                shot("20_liquid_glass_szachownica")
                // Kropla przytrzymana po przesunięciu w prawo: uniesiona (nacisk 1), puszczona wraca na środek.
                preview.performTouchInput { down(Offset(width * .3f, centerY)); moveBy(Offset(width * .45f, 0f)) }
                shot("21_liquid_glass_przytrzymanie")
                preview.performTouchInput { up() }
                compose.onNodeWithContentDescription("Proste szkło").performScrollTo()
                shot("22_liquid_glass_suwaki")
            }
            screen("S02") {
                // Palec na polu wyszukiwania (bez puszczenia, więc bez otwarcia): nacisk, rozciągnięcie, odblask.
                val field = compose.onNodeWithText("Szukaj kontaktu", substring = true)
                field.performTouchInput { down(centerLeft + Offset(width * .6f, 0f)) }
                // Sprężyny nacisku ruszają dopiero, gdy zegar testu idzie naprzód.
                compose.mainClock.advanceTimeBy(700)
                shot("25_liquid_glass_nacisk", settle = 4_000)
                field.performTouchInput { cancel() }
            }
            screen("S02") { dockLens("28_liquid_glass_soczewka_docka") }
            // Blok rozmów jak karta liquid-glass-react, w ciemnym motywie.
            runBlocking { store.update { it.copy(mode = ThemeMode.Dark) } }
            screen("S02") { shot("26_liquid_glass_skrzynka_ciemna", settle = 4_000) }
            screen("S02") { dockLens("29_liquid_glass_soczewka_docka_ciemna") }
            // Tapeta jedwab ciemnego motywu także w zwykłym szkle, bez Liquid Glass.
            runBlocking { store.update { it.copy(liquid = it.liquid.copy(enabled = false)) } }
            screen("S02") { shot("27_ciemna_tapeta_skrzynka", settle = 4_000) }
        } finally { runBlocking { store.update { original } } }
    }

    /** Głosówka: przytrzymanie pustego pola nagrywa z mikrofonu emulatora, puszczenie wkłada ją do szkicu, Wyślij do rozmowy. */
    @Test fun s10_voiceNote() {
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, android.Manifest.permission.RECORD_AUDIO)
        screen("S03") {
            compose.waitUntil(10_000) { compose.onAllNodesWithText("SIM 1", substring = true).fetchSemanticsNodes().isNotEmpty() }
            val field = compose.onNode(hasContentDescription("Wiadomość SMS do", substring = true))
            field.performTextClearance()
            compose.waitForIdle()
            field.performTouchInput { down(center) }
            compose.mainClock.advanceTimeBy(600)
            // Mikrofon nagrywa w czasie rzeczywistym; zegar testu przesuwamy, żeby pole odświeżyło czas i falę.
            repeat(25) { Thread.sleep(100); compose.mainClock.advanceTimeBy(100) }
            shot("30_glosowka_nagrywanie")
            compose.onNode(hasContentDescription("Nagrywanie głosówki", substring = true)).performTouchInput { up() }
            compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("Usuń głosówkę").fetchSemanticsNodes().isNotEmpty() }
            shot("31_glosowka_w_szkicu")
            compose.onNodeWithContentDescription("Wyślij").performClick()
            compose.waitUntil(10_000) {
                compose.onAllNodesWithContentDescription("Usuń głosówkę").fetchSemanticsNodes().isEmpty() &&
                    compose.onAllNodesWithContentDescription("Odtwórz głosówkę").fetchSemanticsNodes().isNotEmpty()
            }
            shot("32_glosowka_w_rozmowie")
            compose.onAllNodesWithContentDescription("Odtwórz głosówkę").onLast().performClick()
            repeat(10) { Thread.sleep(100); compose.mainClock.advanceTimeBy(100) }
            shot("33_glosowka_odtwarzanie")
        }
    }

    /** Palec przytrzymany na środku zakładki „Zaplanowane”: soczewka uniesiona nad nią. */
    private fun dockLens(name: String) {
        val dock = compose.onNodeWithContentDescription("Główne sekcje")
        // Dock to rząd bez akcji 64 + odstępu 10; środkowa zakładka w połowie pigułki.
        dock.performTouchInput { down(Offset((width - (64 + 10).dp.toPx()) / 2f, centerY)) }
        compose.mainClock.advanceTimeBy(700)
        shot(name, settle = 4_000)
        dock.performTouchInput { cancel() }
    }

    private fun screen(id: String, block: () -> Unit) {
        val intent = Intent(context, MainActivity::class.java).putExtra("screen", id).putExtra("frame", false)
        ActivityScenario.launch<MainActivity>(intent).use { compose.waitForIdle(); block() }
    }

    /** [settle]: czas na dorysowanie klatki; szkło Liquid Glass na emulatorze bez GPU rysuje się kilka sekund. */
    private fun shot(name: String, settle: Long = 1_200) {
        compose.waitForIdle()
        Thread.sleep(settle)
        // Zajęty emulator potrafi zwrócić null z takeScreenshot(); kolejna próba zwykle się udaje.
        var bitmap: Bitmap? = null
        repeat(5) { if (bitmap == null) bitmap = instrumentation.uiAutomation.takeScreenshot() ?: null.also { Thread.sleep(1_000) } }
        save(name, requireNotNull(bitmap) { "Brak zrzutu $name" })
    }

    private fun save(name: String, bitmap: Bitmap) {
        val dir = requireNotNull(context.getExternalFilesDir("screens")).apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
