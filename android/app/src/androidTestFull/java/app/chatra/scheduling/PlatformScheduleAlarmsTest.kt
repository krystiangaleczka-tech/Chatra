package app.chatra.scheduling

import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.*
import app.chatra.core.database.ScheduledRow
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Dostarczony alarm „Pytaj”: PendingIntent mógł już zniknąć, ale callback czeka w WorkManagerze.
 * Startowe `reconcile` musi go wtedy zostawić workerowi zamiast przenosić do „wymaga decyzji”.
 */
class PlatformScheduleAlarmsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun deliveredAlarmStaysPendingWhileItsCallbackWaitsInWorkManager() {
        val alarms = PlatformScheduleAlarms(context)
        val row = ScheduledRow(UUID.randomUUID().toString(), UUID.randomUUID().toString(), System.currentTimeMillis(), "", "UTC",
            "Ask", 3, UUID.randomUUID().toString(), "QA", System.currentTimeMillis(), registered = true)
        val work = WorkManager.getInstance(context)
        val name = scheduleDueWork(row.id, row.version)
        assertFalse("Bez PendingIntent i bez pracy alarm nie istnieje", alarms.hasPending(row))
        // Opóźnienie trzyma pracę w kolejce; test kasuje ją przed uruchomieniem.
        work.enqueueUniqueWork(name, ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<ScheduleDueWorker>()
            .setInitialDelay(1, TimeUnit.HOURS).setInputData(workDataOf("id" to row.id, "version" to row.version, "token" to row.token)).build()).result.get()
        try {
            assertTrue(alarms.hasPending(row))
            assertFalse("Inna wersja wiersza ma osobny alarm", alarms.hasPending(row.copy(version = row.version + 1)))
        } finally {
            work.cancelUniqueWork(name).result.get()
        }
        assertFalse("Zakończona praca nie podtrzymuje alarmu", alarms.hasPending(row))
    }
}
