package com.zeitlerit.ncassistant.ui.launch

import android.content.Context
import androidx.core.content.edit
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.zeitlerit.ncassistant.R
import com.zeitlerit.ncassistant.data.local.TaskShortcuts
import com.zeitlerit.ncassistant.domain.TaskType
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Counts runs per task type on the device and publishes the top [MAX_SHORTCUTS] as dynamic shortcuts. */
@Singleton
class LauncherTaskShortcuts
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : TaskShortcuts {
        private val usage by lazy { context.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE) }

        override suspend fun onTaskRun(type: TaskType) {
            // Chat has a fixed shortcut (res/xml/shortcuts.xml).
            if (type.isChat) return
            withContext(Dispatchers.IO) {
                usage.edit(commit = true) {
                    putInt(COUNT + type.id, usage.getInt(COUNT + type.id, 0) + 1)
                    putString(NAME + type.id, type.name)
                }
                publish()
            }
        }

        override fun clear() {
            usage.edit(commit = true) { clear() }
            ShortcutManagerCompat.removeAllDynamicShortcuts(context)
        }

        private fun publish() {
            val shortcuts =
                usage.all.keys
                    .filter { it.startsWith(COUNT) }
                    .map { it.removePrefix(COUNT) }
                    .sortedWith(compareByDescending<String> { usage.getInt(COUNT + it, 0) }.thenBy { it })
                    .take(MAX_SHORTCUTS)
                    .mapIndexed(::shortcut)
            ShortcutManagerCompat.setDynamicShortcuts(context, shortcuts)
        }

        private fun shortcut(
            rank: Int,
            typeId: String,
        ): ShortcutInfoCompat =
            ShortcutInfoCompat
                .Builder(context, "task:$typeId")
                .setShortLabel(usage.getString(NAME + typeId, null)?.ifBlank { null } ?: typeId)
                .setIcon(IconCompat.createWithResource(context, iconFor(typeId)))
                .setIntent(LaunchRequest(typeId).toIntent(context))
                .setRank(rank)
                .build()

        private fun iconFor(typeId: String): Int =
            when (typeId) {
                "core:audio2text" -> R.mipmap.ic_shortcut_mic
                "core:text2image", "core:image2text:ocr" -> R.mipmap.ic_shortcut_image
                else -> R.mipmap.ic_shortcut_sparkle
            }

        companion object {
            /** Launchers show about four entries, and one is the fixed "New conversation". */
            const val MAX_SHORTCUTS = 3
            private const val PREFS_FILE = "task_usage"
            private const val COUNT = "count:"
            private const val NAME = "name:"
        }
    }
