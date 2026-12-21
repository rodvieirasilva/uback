package uback.rodvieirasilva.github.io.ui

import androidx.compose.runtime.Composable
import uback.rodvieirasilva.github.io.ui.components.SectionCard
import uback.rodvieirasilva.github.io.ui.components.Field

/** Device identity: the folder name used under every destination. */
@Composable
internal fun DeviceCard(
    deviceFolder: String,
    onChange: (String) -> Unit,
) {
    SectionCard(title = "DEVICE") {
        Field(
            label = "Device folder (empty = device name)",
            value = deviceFolder,
            onChange = onChange,
        )
    }
}
