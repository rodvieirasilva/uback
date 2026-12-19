import 'package:flutter/widgets.dart';

/// Centralized stable test IDs used across Widget tests, Flutter integration_test,
/// and Android UIAutomator (via Semantics identifier).
abstract final class AppTestKeys {
  // Home screen controls
  static const String modeCopyId = 'mode_copy_btn';
  static const String modeCropId = 'mode_crop_btn';
  static const String limitAllId = 'limit_all_btn';
  static const String limitFilesId = 'limit_files_btn';
  static const String limitMbId = 'limit_mb_btn';
  static const String limitRecentDaysId = 'limit_recent_days_btn';
  static const String limitValueInputId = 'limit_value_input';
  static const String startBackupId = 'start_backup_btn';
  static const String continueBackupId = 'continue_backup_btn';
  static const String pauseBackupId = 'pause_backup_btn';
  static const String resumeBackupId = 'resume_backup_btn';
  static const String stopBackupId = 'stop_backup_btn';
  static const String openSettingsId = 'open_settings_btn';
  static const String testConnectionId = 'test_connection_btn';
  static const String connectionStatusBannerId = 'connection_status_banner';
  static const String appLogoId = 'app_logo';
  static const String appVersionId = 'app_version_label';
  static const String grantMediaPermId = 'grant_media_perm_btn';
  static const String grantAllFilesPermId = 'grant_all_files_perm_btn';

  // Progress counters (text-only, zero previews)
  static const String statTotalId = 'stat_total';
  static const String statTransferredId = 'stat_transferred';
  static const String statRemainingId = 'stat_remaining';
  static const String statSkippedId = 'stat_skipped';
  static const String statFailedId = 'stat_failed';
  static const String statBytesId = 'stat_bytes';
  static const String statElapsedId = 'stat_elapsed';
  static const String statEtaId = 'stat_eta';
  static const String statusStateId = 'status_state';
  static const String statusStageId = 'status_stage';
  static const String statusCurrentFileId = 'status_current_file';
  static const String statusCurrentFileProgressId = 'status_current_file_progress';
  static const String errorLogBtnId = 'error_log_btn';
  static const String retryErrorsBtnId = 'retry_errors_btn';
  static const String errorLogListId = 'error_log_list';

  // Collapsible Media Sources controls on Home screen
  static const String mediaSourcesCollapseId = 'media_sources_collapse_btn';
  static const String mediaSourcesSummaryId = 'media_sources_summary';
  static const String mediaSourcesEstimatingId = 'media_sources_estimating';
  static String sourceToggleId(String sourceId) => 'source_${sourceId}_toggle';
  static ValueKey<String> sourceToggle(String sourceId) => ValueKey(sourceToggleId(sourceId));
  static String sourceExpandId(String sourceId) => 'source_${sourceId}_expand';
  static ValueKey<String> sourceExpand(String sourceId) => ValueKey(sourceExpandId(sourceId));
  static String sourceStatsId(String sourceId) => 'source_${sourceId}_stats';
  static ValueKey<String> sourceStats(String sourceId) => ValueKey(sourceStatsId(sourceId));

  // Settings screen controls
  static const String settingsDestinationTypeId = 'settings_destination_type';
  static const String settingsHostId = 'settings_host_input';
  static const String settingsPortId = 'settings_port_input';
  static const String settingsShareId = 'settings_share_input';
  static const String settingsBasePathId = 'settings_base_path_input';
  static const String settingsUsernameId = 'settings_username_input';
  static const String settingsPasswordId = 'settings_password_input';
  static const String settingsDomainId = 'settings_domain_input';
  static const String settingsWhatsappKeyId = 'settings_whatsapp_key_input';
  static const String settingsTestWhatsappId = 'settings_test_whatsapp_btn';
  static const String settingsTelegramApiIdId = 'settings_telegram_api_id_input';
  static const String settingsTelegramApiHashId = 'settings_telegram_api_hash_input';
  static const String settingsTelegramPhoneId = 'settings_telegram_phone_input';
  static const String settingsTelegramPasswordId = 'settings_telegram_password_input';
  static const String settingsConnectTelegramId = 'settings_connect_telegram_btn';
  static const String settingsTestTelegramId = 'settings_test_telegram_btn';
  static const String settingsPrimaryDestToggleId = 'settings_primary_dest_toggle';
  static const String settingsAddDestinationId = 'settings_add_destination_btn';
  static String settingsDestinationToggleId(String id) => 'settings_dest_toggle_$id';
  static String settingsDestinationTestId(String id) => 'settings_dest_test_$id';
  static String settingsDestinationRemoveId(String id) => 'settings_dest_remove_$id';
  static ValueKey<String> settingsDestinationToggle(String id) =>
      ValueKey(settingsDestinationToggleId(id));
  static ValueKey<String> settingsDestinationTest(String id) =>
      ValueKey(settingsDestinationTestId(id));
  static ValueKey<String> settingsDestinationRemove(String id) =>
      ValueKey(settingsDestinationRemoveId(id));
  static const String settingsDeviceOverrideId = 'settings_device_override_input';
  static const String settingsSaveId = 'settings_save_btn';
  static const String settingsResetDefaultsId = 'settings_reset_defaults_btn';
  static const String settingsTestConnectionId = 'settings_test_connection_btn';
  static const String settingsAllFilesPermId = 'settings_all_files_permission_btn';
  static const String settingsCustomFolderPathId = 'settings_custom_folder_path_input';
  static const String settingsCustomFolderNameId = 'settings_custom_folder_name_input';
  static const String settingsBrowseCustomFolderId = 'settings_browse_custom_folder_btn';
  static const String settingsAddCustomFolderId = 'settings_add_custom_folder_btn';
  static String settingsRemoveCustomFolderId(String id) => 'settings_remove_custom_folder_$id';
  static ValueKey<String> settingsRemoveCustomFolder(String id) =>
      ValueKey(settingsRemoveCustomFolderId(id));

  // Automation section (scheduled backups & gallery auto-sync)
  static const String automationSectionId = 'automation_section';
  static const String scheduleEnableId = 'schedule_enable_toggle';
  static const String scheduleAddId = 'schedule_add_btn';
  static const String scheduleWifiOnlyId = 'schedule_wifi_only_toggle';
  static const String scheduleChargingOnlyId = 'schedule_charging_only_toggle';
  static const String scheduleGallerySyncId = 'schedule_gallery_sync_toggle';
  static const String scheduleHomeSsidId = 'schedule_home_ssid_input';
  static const String scheduleBatteryFloorId = 'schedule_battery_floor_slider';
  static const String schedulePresetSummaryId = 'schedule_preset_summary';
  static const String scheduleRunNowId = 'schedule_run_now_btn';
  static const String scheduleStatusId = 'schedule_status_label';
  static const String galleryAutoSyncSectionId = 'gallery_auto_sync_section';
  static const String scheduleSectionId = 'schedule_section';
  static String scheduleEntryEnabledId(String id) => 'schedule_${id}_enabled';
  static ValueKey<String> scheduleEntryEnabled(String id) =>
      ValueKey(scheduleEntryEnabledId(id));
  static String scheduleDayId(String id, int day) => 'schedule_${id}_day_$day';
  static ValueKey<String> scheduleDay(String id, int day) => ValueKey(scheduleDayId(id, day));
  static String scheduleTimeId(String id) => 'schedule_${id}_time';
  static ValueKey<String> scheduleTime(String id) => ValueKey(scheduleTimeId(id));
  static String scheduleRemoveId(String id) => 'schedule_${id}_remove';
  static ValueKey<String> scheduleRemove(String id) => ValueKey(scheduleRemoveId(id));
  static String scheduleSelectionId(String id) => 'schedule_${id}_selection';
  static ValueKey<String> scheduleSelection(String id) => ValueKey(scheduleSelectionId(id));
  static String scheduleRecentDaysId(String id) => 'schedule_${id}_recent_days';
  static ValueKey<String> scheduleRecentDays(String id) => ValueKey(scheduleRecentDaysId(id));

  // Saved source selections
  static const String savedSelectionButtonId = 'saved_selection_btn';
  static const String saveSelectionButtonId = 'save_selection_btn';
  static const String savedSelectionSheetId = 'saved_selection_sheet';
  static const String selectionReadOnlyNoteId = 'selection_read_only_note';
  static String savedSelectionEntryId(String id) => 'saved_selection_$id';
  static ValueKey<String> savedSelectionEntry(String id) => ValueKey(savedSelectionEntryId(id));
  static String savedSelectionDeleteId(String id) => 'saved_selection_delete_$id';
  static ValueKey<String> savedSelectionDelete(String id) => ValueKey(savedSelectionDeleteId(id));
  static String retentionFieldId(String label) => 'retention_${label.replaceAll(RegExp(r'[^a-zA-Z0-9]+'), '_').toLowerCase()}';
  static ValueKey<String> retentionField(String label) => ValueKey(retentionFieldId(label));

  // ValueKeys for Flutter finder convenience
  static const ValueKey<String> modeCopy = ValueKey(modeCopyId);
  static const ValueKey<String> modeCrop = ValueKey(modeCropId);
  static const ValueKey<String> limitAll = ValueKey(limitAllId);
  static const ValueKey<String> limitFiles = ValueKey(limitFilesId);
  static const ValueKey<String> limitMb = ValueKey(limitMbId);
  static const ValueKey<String> limitRecentDays = ValueKey(limitRecentDaysId);
  static const ValueKey<String> limitValueInput = ValueKey(limitValueInputId);
  static const ValueKey<String> startBackup = ValueKey(startBackupId);
  static const ValueKey<String> continueBackup = ValueKey(continueBackupId);
  static const ValueKey<String> pauseBackup = ValueKey(pauseBackupId);
  static const ValueKey<String> resumeBackup = ValueKey(resumeBackupId);
  static const ValueKey<String> stopBackup = ValueKey(stopBackupId);
  static const ValueKey<String> openSettings = ValueKey(openSettingsId);
  static const ValueKey<String> testConnection = ValueKey(testConnectionId);
  static const ValueKey<String> connectionStatusBanner = ValueKey(connectionStatusBannerId);
  static const ValueKey<String> appLogo = ValueKey(appLogoId);
  static const ValueKey<String> appVersion = ValueKey(appVersionId);
  static const ValueKey<String> grantMediaPerm = ValueKey(grantMediaPermId);
  static const ValueKey<String> grantAllFilesPerm = ValueKey(grantAllFilesPermId);

  static const ValueKey<String> statTotal = ValueKey(statTotalId);
  static const ValueKey<String> statTransferred = ValueKey(statTransferredId);
  static const ValueKey<String> statRemaining = ValueKey(statRemainingId);
  static const ValueKey<String> statSkipped = ValueKey(statSkippedId);
  static const ValueKey<String> statFailed = ValueKey(statFailedId);
  static const ValueKey<String> statBytes = ValueKey(statBytesId);
  static const ValueKey<String> statElapsed = ValueKey(statElapsedId);
  static const ValueKey<String> statEta = ValueKey(statEtaId);
  static const ValueKey<String> statusState = ValueKey(statusStateId);
  static const ValueKey<String> statusStage = ValueKey(statusStageId);
  static const ValueKey<String> statusCurrentFile = ValueKey(statusCurrentFileId);
  static const ValueKey<String> statusCurrentFileProgress =
      ValueKey(statusCurrentFileProgressId);
  static const ValueKey<String> errorLogBtn = ValueKey(errorLogBtnId);
  static const ValueKey<String> retryErrorsBtn = ValueKey(retryErrorsBtnId);
  static const ValueKey<String> errorLogList = ValueKey(errorLogListId);

  static const ValueKey<String> mediaSourcesCollapse = ValueKey(mediaSourcesCollapseId);
  static const ValueKey<String> mediaSourcesSummary = ValueKey(mediaSourcesSummaryId);
  static const ValueKey<String> mediaSourcesEstimating = ValueKey(mediaSourcesEstimatingId);

  static const ValueKey<String> settingsDestinationType = ValueKey(settingsDestinationTypeId);
  static const ValueKey<String> settingsHost = ValueKey(settingsHostId);
  static const ValueKey<String> settingsPort = ValueKey(settingsPortId);
  static const ValueKey<String> settingsShare = ValueKey(settingsShareId);
  static const ValueKey<String> settingsBasePath = ValueKey(settingsBasePathId);
  static const ValueKey<String> settingsUsername = ValueKey(settingsUsernameId);
  static const ValueKey<String> settingsPassword = ValueKey(settingsPasswordId);
  static const ValueKey<String> settingsDomain = ValueKey(settingsDomainId);
  static const ValueKey<String> settingsWhatsappKey = ValueKey(settingsWhatsappKeyId);
  static const ValueKey<String> settingsTestWhatsapp = ValueKey(settingsTestWhatsappId);
  static const ValueKey<String> settingsTelegramApiId = ValueKey(settingsTelegramApiIdId);
  static const ValueKey<String> settingsTelegramApiHash = ValueKey(settingsTelegramApiHashId);
  static const ValueKey<String> settingsTelegramPhone = ValueKey(settingsTelegramPhoneId);
  static const ValueKey<String> settingsTelegramPassword = ValueKey(settingsTelegramPasswordId);
  static const ValueKey<String> settingsConnectTelegram = ValueKey(settingsConnectTelegramId);
  static const ValueKey<String> settingsTestTelegram = ValueKey(settingsTestTelegramId);
  static const ValueKey<String> settingsPrimaryDestToggle = ValueKey(settingsPrimaryDestToggleId);
  static const ValueKey<String> settingsAddDestination = ValueKey(settingsAddDestinationId);
  static const ValueKey<String> settingsDeviceOverride = ValueKey(settingsDeviceOverrideId);
  static const ValueKey<String> settingsSave = ValueKey(settingsSaveId);
  static const ValueKey<String> settingsResetDefaults = ValueKey(settingsResetDefaultsId);
  static const ValueKey<String> settingsTestConnection = ValueKey(settingsTestConnectionId);
  static const ValueKey<String> settingsAllFilesPerm = ValueKey(settingsAllFilesPermId);
  static const ValueKey<String> settingsCustomFolderPath = ValueKey(settingsCustomFolderPathId);
  static const ValueKey<String> settingsCustomFolderName = ValueKey(settingsCustomFolderNameId);
  static const ValueKey<String> settingsBrowseCustomFolder = ValueKey(settingsBrowseCustomFolderId);
  static const ValueKey<String> settingsAddCustomFolder = ValueKey(settingsAddCustomFolderId);

  static const ValueKey<String> automationSection = ValueKey(automationSectionId);
  static const ValueKey<String> scheduleEnable = ValueKey(scheduleEnableId);
  static const ValueKey<String> scheduleAdd = ValueKey(scheduleAddId);
  static const ValueKey<String> scheduleWifiOnly = ValueKey(scheduleWifiOnlyId);
  static const ValueKey<String> scheduleChargingOnly = ValueKey(scheduleChargingOnlyId);
  static const ValueKey<String> scheduleGallerySync = ValueKey(scheduleGallerySyncId);
  static const ValueKey<String> scheduleHomeSsid = ValueKey(scheduleHomeSsidId);
  static const ValueKey<String> scheduleBatteryFloor = ValueKey(scheduleBatteryFloorId);
  static const ValueKey<String> schedulePresetSummary = ValueKey(schedulePresetSummaryId);
  static const ValueKey<String> scheduleRunNow = ValueKey(scheduleRunNowId);
  static const ValueKey<String> scheduleStatus = ValueKey(scheduleStatusId);
  static const ValueKey<String> savedSelectionButton = ValueKey(savedSelectionButtonId);
  static const ValueKey<String> saveSelectionButton = ValueKey(saveSelectionButtonId);
  static const ValueKey<String> selectionReadOnlyNote = ValueKey(selectionReadOnlyNoteId);
}

/// Wraps a widget with a Semantics identifier so both Flutter tests and native UIAutomator
/// can locate elements reliably by test ID.
Widget withTestId(String id, {required Widget child}) {
  return Semantics(
    identifier: id,
    child: child,
  );
}
