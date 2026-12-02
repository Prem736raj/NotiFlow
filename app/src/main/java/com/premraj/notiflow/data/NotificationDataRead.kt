package com.premraj.notiflow.data

import android.database.SQLException
import android.util.Log

internal inline fun <T> readNotificationData(operation: String, read: () -> T): Result<T> {
    val failure = try {
        return Result.success(read())
    } catch (error: RuntimeException) {
        // Avoid linking to the cursor-window exception type, which became public in API 33.
        if (error !is SQLException && error.javaClass.name != "android.database.CursorWindowAllocationException") {
            throw error
        }
        error
    }
    Log.w("NotiFlowStorage", "$operation failed (${failure.javaClass.simpleName})")
    return Result.failure(failure)
}
