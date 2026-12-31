package dev.aitris

import android.content.ComponentName
import android.content.Context
import android.content.res.Resources
import android.util.TypedValue
import android.view.ContextThemeWrapper
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.xmlpull.v1.XmlPullParser

/** The launcher icon, and the splash screen handing off to Theme.AiTris. See issue #41. */
@RunWith(AndroidJUnit4::class)
class AppIconAndSplashTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun Resources.Theme.data(attr: Int): Int =
        TypedValue().also { resolveAttribute(attr, it, true) }.data

    @Test
    fun applicationHasItsOwnIcon() {
        val icon = context.packageManager.getApplicationInfo(context.packageName, 0).icon

        assertEquals("ic_launcher", context.resources.getResourceEntryName(icon))
    }

    /** The launcher label is the player-visible name, so it reads AiTris (the application id stays dev.stackfall). */
    @Test
    fun launcherLabelIsAiTris() {
        assertEquals("AiTris", context.getString(R.string.app_name))
    }

    /** installSplashScreen() applies Theme.AiTris on top of the starting theme, so the post-splash colours win. */
    @Test
    fun activityRunsThemeAiTrisAfterTheSplash() {
        val expected = ContextThemeWrapper(context, R.style.Theme_AiTris).theme
        composeRule.runOnUiThread {
            val actual = composeRule.activity.theme
            assertEquals(expected.data(android.R.attr.colorAccent), actual.data(android.R.attr.colorAccent))
        }
    }

    @Test
    fun activityStartsWithTheSplashTheme() {
        val info = context.packageManager.getActivityInfo(ComponentName(context, MainActivity::class.java), 0)
        assertEquals(R.style.Theme_AiTris_Starting, info.theme)
    }

    /** Another id would be another app to Android, without the player's scores, settings and saved game. */
    @Test
    fun applicationIdStaysDevStackfall() {
        assertEquals("dev.stackfall", context.packageName)
    }

    /**
     * The home screen pins an icon to the component it starts, so the launcher entry keeps the class name
     * from before the package rename, as an alias of [MainActivity].
     */
    @Test
    fun launcherIconStartsTheOldComponentName() {
        val component = checkNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName)?.component)

        assertEquals(ComponentName("dev.stackfall", "dev.stackfall.MainActivity"), component)
        assertEquals(MainActivity::class.java.name, context.packageManager.getActivityInfo(component, 0).targetActivity)
    }

    @Test
    fun applicationHasItsOwnRoundIcon() {
        val parser = context.assets.openXmlResourceParser("AndroidManifest.xml")
        var id = 0
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType == XmlPullParser.START_TAG && parser.name == "application") {
                id = parser.getAttributeResourceValue("http://schemas.android.com/apk/res/android", "roundIcon", 0)
            }
        }
        assertEquals(R.mipmap.ic_launcher_round, id)
    }
}
