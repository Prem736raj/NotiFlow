package com.premraj.notiflow.intelligence

import com.premraj.notiflow.data.NotificationCategory
import com.premraj.notiflow.data.NotificationItem
import com.premraj.notiflow.data.NotificationPriority
import com.premraj.notiflow.data.NotificationState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SensitivePreviewTest {
    @Test
    fun contentRemainsSensitiveAfterCategoryWasChanged() {
        assertEquals(SensitivePreviewKind.VERIFICATION,
            sensitivePreviewKind(item("Your passcode is 123456")))
        assertEquals(SensitivePreviewKind.FINANCIAL,
            sensitivePreviewKind(item("Your account was debited ₹100")))
        assertEquals(SensitivePreviewKind.VERIFICATION,
            sensitivePreviewKind(item("Security code requested")))
    }

    @Test
    fun explicitCategoryIsProtectedAndOrdinaryContentIsVisible() {
        assertEquals(SensitivePreviewKind.FINANCIAL,
            sensitivePreviewKind(item("Update").copy(category = NotificationCategory.PAYMENT)))
        assertNull(sensitivePreviewKind(item("Your parcel has shipped")))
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
