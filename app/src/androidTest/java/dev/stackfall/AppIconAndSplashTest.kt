package dev.stackfall

import android.util.TypedValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.splashscreen.R as SplashR
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The app has its own launcher icon, and after the splash screen the activity runs Theme.Stackfall. See issue #41. */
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

    /**
     * Theme.Stackfall.Starting sets windowSplashScreenBackground; the post-splash theme does not. After
     * launch the activity must run the post-splash theme, so the attribute no longer resolves.
     */
    @Test
    fun activityLeavesTheStartingTheme() {
        val typed = TypedValue()

        val starting = composeRule.activity.theme.resolveAttribute(SplashR.attr.windowSplashScreenBackground, typed, true)

        assertFalse("the activity still uses Theme.Stackfall.Starting", starting)
    }
}
