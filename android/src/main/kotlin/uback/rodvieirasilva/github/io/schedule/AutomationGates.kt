package uback.rodvieirasilva.github.io.schedule

/** Global gates applied to every scheduled run (edited in the Automation card). */
data class AutomationGates(
    val wifiOnly: Boolean = true,
    val chargingOnly: Boolean = false,
    val homeSsid: String = "",
    val batteryFloorPercent: Int = 20,
    val galleryAutoSync: Boolean = false,
) {
    fun normalized(): AutomationGates = copy(
        homeSsid = homeSsid.trim(),
        batteryFloorPercent = batteryFloorPercent.coerceIn(0, 100),
    )
}
