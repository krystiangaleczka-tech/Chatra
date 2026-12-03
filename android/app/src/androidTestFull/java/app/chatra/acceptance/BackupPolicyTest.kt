package app.chatra.acceptance

import android.content.pm.ApplicationInfo
import androidx.test.platform.app.InstrumentationRegistry
import app.chatra.R
import org.junit.Assert.*
import org.junit.Test
import org.xmlpull.v1.XmlPullParser

class BackupPolicyTest {
    @Test
    fun cloudAndDeviceTransferExcludeEveryPrivateStorageDomain() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals(0, context.applicationInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP)
        val expected = setOf("root", "file", "database", "sharedpref", "external", "device_root", "device_file", "device_database", "device_sharedpref")
        val excluded = mutableMapOf<String, MutableSet<String>>()
        context.resources.getXml(R.xml.data_extraction_rules).use { xml ->
            var section: String? = null
            while (xml.eventType != XmlPullParser.END_DOCUMENT) {
                if (xml.eventType == XmlPullParser.START_TAG) {
                    when (xml.name) {
                        "cloud-backup", "device-transfer" -> section = xml.name
                        "include" -> fail("Backup must not restore private state")
                        "exclude" -> {
                            assertEquals(".", xml.getAttributeValue(null, "path"))
                            excluded.getOrPut(requireNotNull(section)) { mutableSetOf() }.add(xml.getAttributeValue(null, "domain"))
                        }
                    }
                }
                xml.next()
            }
        }
        assertEquals(setOf("cloud-backup", "device-transfer"), excluded.keys)
        excluded.values.forEach { assertEquals(expected, it) }
    }
}
