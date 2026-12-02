package com.premraj.notiflow.work

import com.premraj.notiflow.data.NotificationItem
import com.premraj.notiflow.intelligence.sensitivePreviewKind

internal data class ReminderContent(val source: String, val title: String, val body: String?)

/** Null means use generic notification text throughout the private reminder. */
internal fun reminderContent(item: NotificationItem, hideSensitive: Boolean): ReminderContent? {
    if (hideSensitive && sensitivePreviewKind(item) != null) return null
    return ReminderContent(item.appName, item.displayTitle, item.body?.takeIf { it.isNotBlank() })
}
