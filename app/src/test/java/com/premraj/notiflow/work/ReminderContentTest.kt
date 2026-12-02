package com.premraj.notiflow.work

import com.premraj.notiflow.data.NotificationCategory
import com.premraj.notiflow.data.NotificationItem
import com.premraj.notiflow.data.NotificationPriority
import com.premraj.notiflow.data.NotificationState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReminderContentTest {
    @Test fun sensitiveContentStaysHiddenEvenAfterCategoryCorrection() {
        assertNull(reminderContent(item("Your passcode is 123456"), true))
        assertNull(reminderContent(item("Your account was debited ₹100"), true))
        assertNull(reminderContent(item("Update").copy(category = NotificationCategory.PAYMENT), true))
    }

    @Test fun ordinaryContentAndExplicitOptOutRemainAvailable() {
        val ordinary = item("Your parcel has shipped")
        assertEquals(ReminderContent("Example", "Update", ordinary.body), reminderContent(ordinary, true))
        val verification = item("Your passcode is 123456")
        assertEquals(ReminderContent("Example", "Update", verification.body), reminderContent(verification, false))
        assertNull(reminderContent(item("  "), true)?.body)
    }

    private fun item(body: String) = NotificationItem(
        id = 1, notificationKey = "test", packageName = "com.example", appName = "Example",
        title = "Update", body = body, sender = null, postedAt = 1, updatedAt = 1,
        removedAt = null, isActiveOnSystem = true, category = NotificationCategory.MESSAGE,
        priority = NotificationPriority.NORMAL, confidence = 0.8f, categoryOverridden = true,
        priorityOverridden = false, state = NotificationState.LATER, remindAt = 2,
        pinned = false, isVip = false, read = false, amountHint = null
    )
}
