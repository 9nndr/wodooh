package com.wodooh.app

import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wodooh.app.engine.CloudError
import com.wodooh.app.engine.Online
import com.wodooh.app.engine.Secrets
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A cloud tool with no token must fail as an Arabic message the editor can show, never as a
 * bare English stack string, and it must carry the provider name and the raw text to copy.
 */
@RunWith(AndroidJUnit4::class)
class CloudErrorTest {

    @Test
    fun huggingFaceWithoutTokenGivesArabicReason() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        Secrets.clear(ctx, Online.HF_TOKEN)
        val bmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        try {
            Online.cutout(ctx, bmp) {}
            fail("expected a CloudError with no token saved")
        } catch (e: CloudError) {
            assertTrue("reason not Arabic: ${e.arabic}", e.arabic.contains("توكن"))
            assertTrue("provider missing", e.provider == "Hugging Face")
            assertTrue("raw text empty", e.raw.isNotBlank())
            assertTrue("step missing: ${e.step}", e.step == "التوكن")
        }
    }

    @Test
    fun replicateWithoutTokenGivesArabicReason() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        Secrets.clear(ctx, Online.REPLICATE_TOKEN)
        val bmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        try {
            Online.replicate(ctx, bmp) {}
            fail("expected a CloudError with no token saved")
        } catch (e: CloudError) {
            assertTrue("reason not Arabic: ${e.arabic}", e.arabic.contains("توكن"))
            assertTrue("provider missing", e.provider == "Replicate")
            assertTrue("raw text empty", e.raw.isNotBlank())
        }
    }
}
