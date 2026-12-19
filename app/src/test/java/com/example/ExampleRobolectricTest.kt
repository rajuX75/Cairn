package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.cairn.core.common.ByteFormatter
import com.cairn.core.common.Redacted
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ExampleRobolectricTest {

    @Test
    fun `app name matches Cairn brand`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Cairn", appName)
    }

    @Test
    fun `redacted wrapper never exposes token in toString`() {
        val token = Redacted("hf_super_secret_token_12345")
        assertEquals("<redacted>", token.toString())
        assertFalse(token.toString().contains("hf_super_secret"))
        assertEquals("hf_super_secret_token_12345", token.expose())
    }

    @Test
    fun `byte formatter formats GB and MB cleanly`() {
        assertEquals("4.0 GB", ByteFormatter.formatBytes(4L * 1024L * 1024L * 1024L))
        assertEquals("512 MB", ByteFormatter.formatBytes(512L * 1024L * 1024L))
    }
}
