package com.premraj.notiflow.intelligence

import com.premraj.notiflow.data.NotificationCategory
import com.premraj.notiflow.data.NotificationItem

enum class SensitivePreviewKind { VERIFICATION, FINANCIAL }

/** Best-effort detection also examines the content when a category was manually changed. */
fun sensitivePreviewKind(item: NotificationItem, containsOtp: Boolean = false): SensitivePreviewKind? {
    if (containsOtp || item.category == NotificationCategory.OTP ||
        ActionExtractor.extractOtpCode(item.title, item.body) != null
    ) return SensitivePreviewKind.VERIFICATION
    if (item.category == NotificationCategory.PAYMENT || item.expenseTransaction != null) {
        return SensitivePreviewKind.FINANCIAL
    }
    return when (LocalIntelligence.classify(item.packageName, item.title, item.body, item.sender).category) {
        NotificationCategory.OTP -> SensitivePreviewKind.VERIFICATION
        NotificationCategory.PAYMENT -> SensitivePreviewKind.FINANCIAL
        else -> null
    }
}
