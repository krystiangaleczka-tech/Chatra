package app.chatra.acceptance

import android.Manifest
import android.content.pm.PackageManager
import android.provider.Telephony
import androidx.core.content.ContextCompat
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.test.platform.app.InstrumentationRegistry
import app.chatra.ChatraApplication
import app.chatra.core.database.ChatraDatabase
import app.chatra.search.SystemSearch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Reads only the exact QA marker through the app's existing permission. No UiAutomation or data export. */
class ManualSearchDiagnosticTest {
    @Test fun exactSentSmsAndSearchIndex() = runBlocking {
        val arguments = InstrumentationRegistry.getArguments()
        assumeTrue(arguments.getString("runManualSearchDiagnostic") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED)
        val body = arguments.getString("manualSearchBody") ?: "Chatra QA TalkBack 20261114"
        require(body.startsWith("Chatra QA ") && body.length <= 200)
        val ids = mutableListOf<Long>()
        val types = mutableListOf<Int>()
        context.contentResolver.query(Telephony.Sms.CONTENT_URI, arrayOf("_id", "type"), "body=?", arrayOf(body), null)!!.use { cursor ->
            while (cursor.moveToNext()) { ids += cursor.getLong(0); types += cursor.getInt(1) }
        }
        val db = ChatraDatabase.open(context)
        try {
            suspend fun indexed(): Int = db.search().query(SimpleSQLiteQuery("SELECT * FROM SearchDocument WHERE kind='SMS' AND body=?", arrayOf(body))).count { it.providerId in ids }
            suspend fun fts(): Int = db.search().query(SimpleSQLiteQuery(
                "SELECT d.* FROM SearchDocument d JOIN SearchFts f ON f.rowid=d.rowid WHERE d.kind='SMS' AND d.body=? AND SearchFts MATCH ?",
                arrayOf(body, "\"chatra*\" \"qa*\" \"talk*\""),
            )).count { it.providerId in ids }
            val before = indexed()
            val beforeFts = fts()
            val search = (context.applicationContext as ChatraApplication).container(false).search as SystemSearch
            withTimeout(180_000) { search.rebuildNow() }
            val result = JSONObject().put("providerCopies", ids.size).put("sentCopies", types.count { it == 2 })
                .put("indexedBeforeStartup", before).put("ftsBeforeStartup", beforeFts)
                .put("indexedAfterRefresh", indexed()).put("ftsAfterRefresh", fts())
            InstrumentationRegistry.getInstrumentation().sendStatus(2, android.os.Bundle().apply { putString("stream", "\nMANUAL_SEARCH_DIAGNOSTIC=$result\n") })
            assertEquals("Exactly one QA SMS must exist in the sent provider", 1, types.count { it == 2 })
            assertEquals("The QA SMS must be indexed after history refresh", 1, result.getInt("indexedAfterRefresh"))
            assertEquals("The QA SMS must match the partial query", 1, result.getInt("ftsAfterRefresh"))
        } finally { db.close() }
    }
}
