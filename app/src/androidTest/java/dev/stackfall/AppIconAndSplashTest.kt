package dev.stackfall

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The application has its own launcher icon, not the system default. See issue #41. */
@RunWith(AndroidJUnit4::class)
class AppIconAndSplashTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun applicationHasItsOwnIcon() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val icon = context.packageManager.getApplicationInfo(context.packageName, 0).icon

        assertNotEquals("the application has no icon", 0, icon)
        assertNotEquals("the application still has the system default icon", android.R.mipmap.sym_def_app_icon, icon)
        assertEquals("ic_launcher", context.resources.getResourceEntryName(icon))
    }
}
