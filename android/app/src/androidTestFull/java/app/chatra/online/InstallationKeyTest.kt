package app.chatra.online

import android.os.Build
import android.util.Base64
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

class InstallationKeyTest {
    @Test
    fun lostKeystoreKeyRequiresActivationAndNewKeyCannotValidateOldSignature() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue("Use the isolated QA package on a physical device", Build.HARDWARE in listOf("ranchu", "goldfish") || context.packageName.endsWith(".qa"))
        val key = InstallationKey()
        val message = "CHATRA_QA_KEY_RECOVERY"
        try {
            val original = key.publicKey()
            val signature = key.sign(message)
            fun verifies(publicKey: String): Boolean {
                val decoded = Base64.decode(publicKey, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
                val certificateKey = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(decoded))
                return Signature.getInstance("SHA256withECDSA").run {
                    initVerify(certificateKey)
                    update(message.toByteArray(Charsets.US_ASCII))
                    verify(Base64.decode(signature, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP))
                }
            }
            assertTrue(verifies(original))
            key.delete()
            try {
                key.sign(message)
                fail("The deleted installation key must require activation")
            } catch (error: OnlineError) {
                assertEquals(401, error.status)
                assertEquals("binding_required", error.code)
            }
            val replacement = key.publicKey()
            assertNotEquals(original, replacement)
            assertFalse(verifies(replacement))
        } finally { key.delete() }
    }
}
