package com.premraj.notiflow.ui

internal enum class LaterGroup { DUE, UPCOMING, UNSCHEDULED }

internal fun laterGroup(remindAt: Long?, now: Long): LaterGroup = when {
    remindAt == null -> LaterGroup.UNSCHEDULED
    remindAt <= now -> LaterGroup.DUE
    else -> LaterGroup.UPCOMING
}
