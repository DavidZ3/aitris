package dev.stackfall.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.stackfall.data.GameSettings
import dev.stackfall.data.SettingsRepository
import dev.stackfall.data.dataStore
import dev.stackfall.ui.theme.DuskPalette
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val DAS_SLIDER_TAG = "das_slider"
internal const val ARR_SLIDER_TAG = "arr_slider"

/** Test tag of the switch in the row labelled [label]. */
internal fun switchTag(label: String): String = "switch $label"

private val DAS_RANGE = 50..300
private const val DAS_STEP_MS = 10
private val ARR_RANGE = 0..100
private const val ARR_STEP_MS = 5

/**
 * The settings of the game. Each change is saved at once; the game reads them when it starts. Until
 * the stored settings have loaded, no setting is shown. [repository] defaults to the one over the
 * app's DataStore; tests pass their own. See APP.md sections 9 and 10.
 */
@Composable
fun SettingsScreen(onBack: () -> Unit, repository: SettingsRepository? = null) {
    val context = LocalContext.current
    val actualRepository =
        repository ?: remember { SettingsRepository(context.applicationContext.dataStore) }
    val settingsFlow = remember(actualRepository) { actualRepository.settings }
    val stored by settingsFlow.collectAsStateWithLifecycle(initialValue = null as GameSettings?)
    // What the controls show once the user has changed something. It does not wait for the write,
    // so a second tap starts from the first one and a dragged thumb is not pulled back.
    var edited by remember { mutableStateOf<GameSettings?>(null) }
    val scope = rememberCoroutineScope()

    fun change(
        edit: GameSettings.() -> GameSettings,
        write: suspend SettingsRepository.() -> Unit,
    ) {
        edited = (edited ?: stored)?.edit()
        // Started at once and not cancellable: leaving the screen must not drop the write.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            withContext(NonCancellable) { actualRepository.write() }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(DuskPalette.background)
            .safeDrawingPadding()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Settings", color = DuskPalette.text, fontSize = 28.sp)
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val shown = edited ?: stored
            if (shown != null) {
                SwitchRow("Haptics", shown.haptics) { on ->
                    change({ copy(haptics = on) }) { setHaptics(on) }
                }
                SwitchRow("Sound", shown.sound) { on ->
                    change({ copy(sound = on) }) { setSound(on) }
                }
                SwitchRow("Music", shown.music) { on ->
                    change({ copy(music = on) }) { setMusic(on) }
                }
                SwitchRow("Ghost piece", shown.ghost) { on ->
                    change({ copy(ghost = on) }) { setGhost(on) }
                }
                SliderRow(
                    "Auto-repeat delay (DAS)",
                    shown.dasMs,
                    DAS_RANGE,
                    DAS_STEP_MS,
                    Modifier.testTag(DAS_SLIDER_TAG),
                ) { ms -> change({ copy(dasMs = ms) }) { setDasMs(ms) } }
                SliderRow(
                    "Auto-repeat speed (ARR)",
                    shown.arrMs,
                    ARR_RANGE,
                    ARR_STEP_MS,
                    Modifier.testTag(ARR_SLIDER_TAG),
                ) { ms -> change({ copy(arrMs = ms) }) { setArrMs(ms) } }
            }
        }
        TextButton(onClick = onBack) { Text("Back") }
    }
}

/** A label with a switch at the end of the row. The whole row toggles. */
@Composable
private fun SwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingLabel(label, Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = null,
            modifier = Modifier.testTag(switchTag(label)),
            colors = SwitchDefaults.colors(
                checkedThumbColor = DuskPalette.background,
                checkedTrackColor = DuskPalette.accent,
                uncheckedThumbColor = DuskPalette.textMuted,
                uncheckedTrackColor = DuskPalette.wellBackground,
                uncheckedBorderColor = DuskPalette.textMuted,
            ),
        )
    }
}

/**
 * A label and its value in milliseconds over a slider that moves in steps of [step]. [onChange] is
 * called during a drag too, each time the thumb reaches another step.
 */
@Composable
private fun SliderRow(
    label: String,
    value: Int,
    range: IntRange,
    step: Int,
    sliderModifier: Modifier = Modifier,
    onChange: (Int) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SettingLabel(label, Modifier.weight(1f))
            Text("$value ms", color = DuskPalette.textMuted, fontSize = 16.sp)
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { position ->
                val steps = ((position - range.first) / step).roundToInt()
                val snapped = (range.first + steps * step).coerceIn(range)
                if (snapped != value) onChange(snapped)
            },
            modifier = sliderModifier.semantics { contentDescription = label },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = (range.last - range.first) / step - 1,
            colors = SliderDefaults.colors(
                thumbColor = DuskPalette.accent,
                activeTrackColor = DuskPalette.accent,
                activeTickColor = DuskPalette.background,
                inactiveTrackColor = DuskPalette.wellBorder,
                inactiveTickColor = DuskPalette.textMuted,
            ),
        )
    }
}

@Composable
private fun SettingLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, color = DuskPalette.text, fontSize = 16.sp)
}
