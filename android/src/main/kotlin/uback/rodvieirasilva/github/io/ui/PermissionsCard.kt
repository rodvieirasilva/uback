package uback.rodvieirasilva.github.io.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import uback.rodvieirasilva.github.io.ui.components.SectionCard
import uback.rodvieirasilva.github.io.ui.components.SettingRow
import uback.rodvieirasilva.github.io.ui.theme.UbackStatusColors

/** Every runtime permission the app can ask for, with its current state. */
@Composable
internal fun PermissionsCard(
    permissions: Map<String, Boolean>,
    onRequestPermissions: () -> Unit,
    onOpenAllFiles: () -> Unit,
) {
    SectionCard(
        title = "PERMISSIONS",
        subtitle = "Granted permissions are marked with a check; grant the rest here.",
    ) {
        PermissionRow(
            label = "Media access",
            granted = permissions["hasMedia"] == true,
            onGrant = onRequestPermissions,
        )
        PermissionRow(
            label = "All files access",
            granted = permissions["hasAllFiles"] == true,
            onGrant = onOpenAllFiles,
        )
        PermissionRow(
            label = "Notifications",
            granted = permissions["hasNotifications"] == true,
            onGrant = onRequestPermissions,
        )
        PermissionRow(
            label = "Contacts, SMS & call logs (snapshots)",
            granted = permissions["hasSnapshots"] == true,
            onGrant = onRequestPermissions,
        )
    }
}

@Composable
private fun PermissionRow(label: String, granted: Boolean, onGrant: () -> Unit) {
    SettingRow(
        title = label,
        leading = {
            Icon(
                imageVector = if (granted) Icons.Filled.Check else Icons.Filled.Close,
                contentDescription = if (granted) "Granted" else "Not granted",
                tint = if (granted) {
                    UbackStatusColors.success
                } else {
                    MaterialTheme.colorScheme.error
                },
            )
        },
        trailing = {
            if (!granted) TextButton(onClick = onGrant) { Text("Grant") }
        },
    )
}
