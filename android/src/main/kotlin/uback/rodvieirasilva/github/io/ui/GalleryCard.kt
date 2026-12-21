package uback.rodvieirasilva.github.io.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import uback.rodvieirasilva.github.io.schedule.ScheduleController
import uback.rodvieirasilva.github.io.ui.components.SectionCard

/** Gallery-specific automation: mirror new media on a fixed cadence. */
@Composable
internal fun GalleryCard(scheduleController: ScheduleController) {
    val gates by scheduleController.gates.collectAsState()

    SectionCard(title = "GALLERY") {
        TaggedSwitchRow(
            title = "Gallery auto-sync",
            subtitle = "Mirrors new gallery media every 6 hours, independent of the schedule " +
                "windows below.",
            checked = gates.galleryAutoSync,
            onChange = { scheduleController.updateGates(gates.copy(galleryAutoSync = it)) },
            tag = TestKeys.GALLERY_SYNC,
        )
    }
}
