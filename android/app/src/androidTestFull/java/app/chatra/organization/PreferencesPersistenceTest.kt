package app.chatra.organization

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.platform.app.InstrumentationRegistry
import app.chatra.core.model.*
import app.chatra.prefs.DataStorePreferences
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class PreferencesPersistenceTest {
    @Test fun everyAppearanceAndSendingOptionSurvivesStoreRecreationAndReset() = runBlocking<Unit> {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = java.io.File(context.filesDir, "qa-${UUID.randomUUID()}.preferences_pb")
        var scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            fun store() = DataStorePreferences(context, scope, "qa", PreferenceDataStoreFactory.create(scope = scope) { file })
            var prefs = store()
            val appearance = AppearancePrefs(Composition.Graphite, ThemeMode.Auto, Density.Compact, 7, true, true, LiquidGlassPrefs(true, .1f, .2f, .3f, .4f, true))
            val sending = SendingPrefs(SubscriptionId(17), 10, false, MediaVariant.NoLocationCopy, "QA SIM", false)
            val overrides = mapOf(
                "thread-a" to AppearanceOverride(composition = Composition.Mist, background = ConversationBackground.Photo,
                    backgroundPhoto = AttachmentId.new(), accent = ConversationAccent.Plum, bubbles = BubbleStyle.SoftSquare),
                "thread-b" to AppearanceOverride(mode = ThemeMode.Dark, background = ConversationBackground.Blue, accent = ConversationAccent.Forest),
            )
            prefs.appearance.update { appearance }; prefs.sending.update { sending }
            prefs.threads.update { overrides }
            scope.coroutineContext[Job]!!.cancelAndJoin()
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            prefs = store()
            assertEquals(appearance, prefs.appearance.value.value)
            assertEquals(sending, prefs.sending.value.value)
            assertEquals(overrides, prefs.threads.value.value)
            prefs.appearance.update { AppearancePrefs.Default }
            prefs.threads.update { it - "thread-a" }
            assertEquals(sending, prefs.sending.value.value)
            val remaining = mapOf("thread-b" to overrides.getValue("thread-b"))
            withTimeout(5000) { prefs.threads.value.first { it == remaining } }
            scope.coroutineContext[Job]!!.cancelAndJoin()
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            prefs = store()
            assertEquals(AppearancePrefs.Default, prefs.appearance.value.value)
            assertEquals(sending, prefs.sending.value.value)
            assertEquals(remaining, prefs.threads.value.value)
        } finally { scope.coroutineContext[Job]!!.cancelAndJoin(); file.delete() }
    }
    @Test fun legacyThreadOverridesKeepInheritanceWhenNewFieldsAreAbsentOrInvalid() = runBlocking<Unit> {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = java.io.File(context.filesDir, "qa-legacy-${UUID.randomUUID()}.preferences_pb")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val data = PreferenceDataStoreFactory.create(scope = scope) { file }
            data.edit { values ->
                values[stringPreferencesKey("thread_appearance_old")] = "Graphite|Dark|Compact|6|true|false"
                values[stringPreferencesKey("thread_appearance_invalid")] = "||||false|false|unknown|invalid-id|unknown|unknown"
            }
            val prefs = DataStorePreferences(context, scope, "qa", data)
            assertEquals(AppearanceOverride(Composition.Graphite, ThemeMode.Dark, Density.Compact, 6, true, false), prefs.threads.value.value["old"])
            assertEquals(AppearanceOverride(), prefs.threads.value.value["invalid"])
        } finally { scope.coroutineContext[Job]!!.cancelAndJoin(); file.delete() }
    }

}
