package uback.rodvieirasilva.github.io.ui

import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import uback.rodvieirasilva.github.io.ui.components.SettingRow

/**
 * A settings switch whose test tag sits on the switch itself, so tests can
 * assert its toggle state instead of the surrounding row.
 */
@Composable
internal fun TaggedSwitchRow(
    title: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    tag: String,
    subtitle: String? = null,
) {
    SettingRow(
        title = title,
        subtitle = subtitle,
        trailing = {
            Switch(
                checked = checked,
                onCheckedChange = onChange,
                modifier = Modifier.testTag(tag),
            )
        },
    )
}
