package com.premraj.notiflow.util

import com.premraj.notiflow.data.NotificationStore
import com.premraj.notiflow.data.UserPreferences
import org.json.JSONObject

internal data class RestoredArchiveCounts(
    val notifications: Int,
    val vipRules: Int,
    val automationRules: Int
)

/** Merge archive data, then apply the resulting VIP rules to the whole inbox. */
internal suspend fun restoreArchiveData(
    root: JSONObject,
    store: NotificationStore,
    preferences: UserPreferences
): RestoredArchiveCounts {
    val notifications = BackupExporter.notificationItemsFromArchive(root)
    val archiveVipRules = BackupExporter.vipRulesFromArchive(root)
    val archiveAutomationRules = BackupExporter.automationRulesFromArchive(root)

    val imported = store.importNotifications(notifications)
    val vipImported = preferences.addVipRules(archiveVipRules)
    val mergedVipRules = preferences.vipRules()
    val automationImported = preferences.addAutomationRules(archiveAutomationRules)
    store.synchronizeVipFlags(mergedVipRules)
    return RestoredArchiveCounts(imported, vipImported, automationImported)
}
