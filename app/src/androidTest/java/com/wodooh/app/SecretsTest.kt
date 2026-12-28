package com.wodooh.app

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wodooh.app.engine.Secrets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** The token has to survive a restart, stay encrypted on disk, and only ever be shown masked. */
@RunWith(AndroidJUnit4::class)
class SecretsTest {

    @Test
    fun tokenIsEncryptedAndMasked() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val token = "hf_abcdefgh1234"
        Secrets.save(ctx, "test-token", token)
        assertEquals(token, Secrets.load(ctx, "test-token"))
        assertEquals("••••1234", Secrets.masked(ctx, "test-token"))

        val raw = ctx.getSharedPreferences("wodooh-secrets", Context.MODE_PRIVATE).getString("test-token", null)
        assertFalse("token stored in clear text", raw != null && raw.contains("abcdefgh"))

        Secrets.clear(ctx, "test-token")
        assertNull(Secrets.load(ctx, "test-token"))
    }
}
