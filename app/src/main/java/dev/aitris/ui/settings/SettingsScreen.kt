package dev.aitris.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.aitris.data.GameSettings
import dev.aitris.data.NextPieces
import dev.aitris.data.SettingsRepository
import dev.aitris.data.dataStore
import dev.aitris.input.SwipeSensitivity
import dev.aitris.ui.theme.LocalPalette
import java.io.IOException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val SENSITIVITY_TITLE = "Swipe sensitivity"
private const val NEXT_PIECES_TITLE = "Next pieces"

/** Test tag of the switch in the row labelled [label]. */
internal fun switchTag(label: String): String = "switch $label"

/**
 * The settings of the game. Each change is saved at once; the game reads them when it starts. Until
 * the stored settings have loaded, no setting is shown. A change that cannot be written is dropped.
 * [repository] defaults to the one over the app's DataStore; tests pass their own. See APP.md
 * sections 9 and 10.
 */
@Composable
fun SettingsScreen(onBack: () -> Unit, repository: SettingsRepository? = null) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val actualRepository =
        repository ?: remember { SettingsRepository(context.applicationContext.dataStore) }
    val settingsFlow = remember(actualRepository) { actualRepository.settings }
    val stored by settingsFlow.collectAsStateWithLifecycle(initialValue = null as GameSettings?)
    // While writes are under way the switches show `edited`, so a second tap starts from the first.
    // It is dropped when the last write ends, stored or failed: the screen then shows what is
    // stored, and an older failure never undoes a newer tap that is still being written.
    var edited by remember { mutableStateOf<GameSettings?>(null) }
    var pendingWrites by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    fun change(
        edit: GameSettings.() -> GameSettings,
        write: suspend SettingsRepository.() -> Unit,
    ) {
        edited = (edited ?: stored)?.edit()
        pendingWrites++
        // Started at once and not cancellable: leaving the screen must not drop the write.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                withContext(NonCancellable) { actualRepository.write() }
            } catch (ignored: IOException) {
                // Nothing was stored; dropping `edited` below shows the stored value again.
            }
            pendingWrites--
            if (pendingWrites == 0) edited = null
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(palette.background)
            .safeDrawingPadding()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Settings", color = palette.text, fontSize = 28.sp)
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
                ChoiceRow(SENSITIVITY_TITLE, SwipeSensitivity.entries, shown.swipeSensitivity, ::sensitivityLabel) { level ->
                    change({ copy(swipeSensitivity = level) }) { setSwipeSensitivity(level) }
                }
                ChoiceRow(NEXT_PIECES_TITLE, NextPieces.entries, shown.nextPieces, ::nextPiecesLabel) { place ->
                    change({ copy(nextPieces = place) }) { setNextPieces(place) }
                }
            }
        }
        TextButton(onClick = onBack) { Text("Back") }
    }
}

/** A label with a switch at the end of the row. The whole row toggles. */
@Composable
private fun SwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val palette = LocalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), color = palette.text, fontSize = 16.sp)
        Switch(
            checked = checked,
            onCheckedChange = null,
            modifier = Modifier.testTag(switchTag(label)),
            colors = SwitchDefaults.colors(
                checkedThumbColor = palette.background,
                checkedTrackColor = palette.accent,
                uncheckedThumbColor = palette.textMuted,
                uncheckedTrackColor = palette.wellBackground,
                uncheckedBorderColor = palette.textMuted,
            ),
        )
    }
}

/** A [title] over one radio button for each of the [options]. Options that do not fit wrap. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChoiceRow(title: String, options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    val palette = LocalPalette.current
    Column(Modifier.fillMaxWidth()) {
        Text(title, Modifier.padding(top = 8.dp), color = palette.text, fontSize = 16.sp)
        FlowRow(
            Modifier.fillMaxWidth().selectableGroup().semantics { contentDescription = title },
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            options.forEach { option ->
                Row(
                    Modifier
                        .selectable(selected = option == selected, role = Role.RadioButton) { onSelect(option) }
                        .heightIn(min = 48.dp)
                        .padding(end = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = option == selected,
                        onClick = null,
                        colors = RadioButtonDefaults.colors(
                            selectedColor = palette.accent,
                            unselectedColor = palette.textMuted,
                        ),
                    )
                    Text(label(option), color = palette.text, fontSize = 16.sp)
                }
            }
        }
    }
}

private fun sensitivityLabel(level: SwipeSensitivity): String = when (level) {
    SwipeSensitivity.LOW -> "Low"
    SwipeSensitivity.NORMAL -> "Normal"
    SwipeSensitivity.HIGH -> "High"
}

private fun nextPiecesLabel(place: NextPieces): String = when (place) {
    NextPieces.LEFT -> "Left"
    NextPieces.RIGHT -> "Right"
    NextPieces.TOP -> "Top"
}
