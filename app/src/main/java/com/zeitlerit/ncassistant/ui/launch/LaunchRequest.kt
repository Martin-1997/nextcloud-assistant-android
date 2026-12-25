package com.zeitlerit.ncassistant.ui.launch

import android.content.Context
import android.content.Intent
import android.os.Bundle
import com.zeitlerit.ncassistant.MainActivity

/** Opening the app at a task type instead of the start screen, e.g. from a launcher shortcut. */
data class LaunchRequest(
    val taskTypeId: String,
    /** Chat only: start a new conversation instead of showing the latest one. */
    val newConversation: Boolean = false,
) {
    fun toIntent(context: Context): Intent =
        Intent(context, MainActivity::class.java)
            .setAction(ACTION_OPEN_TASK_TYPE)
            .putExtra(EXTRA_TASK_TYPE, taskTypeId)
            .putExtra(EXTRA_NEW_CONVERSATION, newConversation)

    fun toBundle(): Bundle =
        Bundle().apply {
            putString(EXTRA_TASK_TYPE, taskTypeId)
            putBoolean(EXTRA_NEW_CONVERSATION, newConversation)
        }

    companion object {
        // Also used in res/xml/shortcuts.xml.
        const val ACTION_OPEN_TASK_TYPE = "com.zeitlerit.ncassistant.action.OPEN_TASK_TYPE"
        const val EXTRA_TASK_TYPE = "com.zeitlerit.ncassistant.extra.TASK_TYPE"
        const val EXTRA_NEW_CONVERSATION = "com.zeitlerit.ncassistant.extra.NEW_CONVERSATION"

        fun fromBundle(bundle: Bundle): LaunchRequest? =
            bundle.getString(EXTRA_TASK_TYPE)?.takeIf { it.isNotBlank() }?.let { id ->
                LaunchRequest(id, bundle.getBoolean(EXTRA_NEW_CONVERSATION))
            }

        /** Null for any other intent. */
        fun fromIntent(intent: Intent?): LaunchRequest? {
            if (intent?.action != ACTION_OPEN_TASK_TYPE) return null
            // Opened again from the recent apps: that is not a new request.
            if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
            val id = intent.getStringExtra(EXTRA_TASK_TYPE)?.takeIf { it.isNotBlank() } ?: return null
            // Extras in a shortcut's XML may arrive as strings.
            val newConversation =
                intent.getBooleanExtra(EXTRA_NEW_CONVERSATION, false) || intent.getStringExtra(EXTRA_NEW_CONVERSATION) == "true"
            return LaunchRequest(id, newConversation)
        }
    }
}
