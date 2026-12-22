package uback.rodvieirasilva.github.io.ui

/**
 * Stable semantics tags for UI tests.
 *
 * Tests target these keys instead of layout structure or translated text, so
 * copy and visual changes never break them.
 */
object TestKeys {
    const val SOURCE_TREE = "source_tree"
    const val SOURCES_SELECTED = "sources_selected"
    const val REFRESH_ESTIMATE = "refresh_estimate"

    const val PRESET_GALLERY = "preset_gallery"
    const val PRESET_GALLERY_CHATS = "preset_gallery_chats"
    const val PRESET_EVERYTHING = "preset_everything"
    const val SAVE_SELECTION = "save_selection"
    const val SAVE_SELECTION_NAME = "save_selection_name"
    const val SAVE_SELECTION_CONFIRM = "save_selection_confirm"

    const val MODE_COPY = "mode_copy"
    const val MODE_CROP = "mode_crop"
    const val LIMIT_VALUE = "limit_value"
    const val START_RUN = "start_run"
    const val PAUSE_RUN = "pause_run"
    const val STOP_RUN = "stop_run"
    const val RETRY_ERRORS = "retry_errors"

    const val SELECTIONS_CARD = "selections_card"
    const val SHOW_ALL_SELECTIONS = "show_all_selections"

    const val ADD_DESTINATION = "add_destination"
    const val RETENTION = "retention"
    const val SCHEDULE_ENABLED = "schedule_enabled"
    const val ADD_SCHEDULE = "add_schedule"
    const val SAVE_SCHEDULE = "save_schedule"
    const val RUN_NOW = "run_now"
    const val GALLERY_SYNC = "gallery_sync"
    const val WIFI_ONLY = "wifi_only"
    const val CHARGING_ONLY = "charging_only"
    const val HOME_SSID = "home_ssid"
    const val BATTERY_FLOOR = "battery_floor"

    fun selectionRow(id: String): String = "selection_row_$id"

    fun selectionPreset(id: String): String = "selection_preset_$id"
    fun sourceRow(id: String): String = "source_row_$id"
    fun sourceChevron(id: String): String = "source_chevron_$id"
    fun sourceCheckbox(id: String): String = "source_checkbox_$id"

    fun destinationCard(id: String): String = "destination_card_$id"
    fun destinationEnabled(id: String): String = "destination_enabled_$id"
    fun destinationRemove(id: String): String = "destination_remove_$id"
    fun destinationName(id: String): String = "destination_name_$id"
    fun destinationTest(id: String): String = "destination_test_$id"
    fun retentionField(key: String): String = "retention_$key"
    fun retentionOption(key: String, value: Int): String = "retention_${key}_$value"

    fun scheduleWindow(id: String): String = "schedule_window_$id"
    fun scheduleEnabled(id: String): String = "schedule_enabled_$id"
    fun scheduleRemove(id: String): String = "schedule_remove_$id"
    fun scheduleDay(id: String, day: Int): String = "schedule_day_${id}_$day"
    fun scheduleSelection(id: String): String = "schedule_selection_$id"
    fun scheduleSelectionOption(id: String, selectionId: String): String =
        "schedule_selection_${id}_${selectionId.ifEmpty { "current" }}"
    fun scheduleRunNow(id: String): String = "schedule_run_now_$id"
    fun scheduleAdvanced(id: String): String = "schedule_advanced_$id"
    fun scheduleMode(id: String, mode: String): String = "schedule_mode_${id}_$mode"

    fun customFolderOptions(id: String): String = "custom_folder_options_$id"
    fun customFormatter(id: String): String = "custom_formatter_$id"
    fun customFormatterOption(id: String, type: String): String =
        "custom_formatter_${id}_${type.ifEmpty { "default" }}"
    fun customFolderRetention(id: String): String = "custom_folder_retention_$id"
    fun customFolderRetentionOption(id: String, value: Int?): String =
        "custom_folder_retention_${id}_${value ?: "default"}"
}
