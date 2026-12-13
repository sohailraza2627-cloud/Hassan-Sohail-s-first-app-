package com.example

import android.content.Context
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("Academy Manager", appName)
  }

  @Test
  fun `urdu localization resolves core and formatted strings cleanly`() {
    val baseContext = ApplicationProvider.getApplicationContext<Context>()
    val config = Configuration(baseContext.resources.configuration).apply {
      setLocale(Locale.forLanguageTag("ur"))
    }
    val urContext = baseContext.createConfigurationContext(config)
    assertEquals("اکیڈمی مینیجر", urContext.getString(R.string.app_name))
    assertEquals("اردو", urContext.getString(R.string.language_urdu))
    val pendingLabel = urContext.getString(R.string.metric_pending_breakdown, "Rs 2,000", "Rs 500")
    assertTrue(pendingLabel.contains("Rs 2,000"))
    assertTrue(pendingLabel.contains("Rs 500"))
  }
}
