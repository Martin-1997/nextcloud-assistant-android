package com.zeitlerit.ncassistant.data.local

import com.zeitlerit.ncassistant.domain.TaskType

/** Shortcuts (long press on the app icon) for the task types the user runs most. */
interface TaskShortcuts {
    /** A task of this type was started. */
    suspend fun onTaskRun(type: TaskType)

    /** Forgets the usage and removes the shortcuts (sign-out). */
    fun clear()

    companion object {
        /** For tests that don't care. */
        val None =
            object : TaskShortcuts {
                override suspend fun onTaskRun(type: TaskType) = Unit

                override fun clear() = Unit
            }
    }
}
