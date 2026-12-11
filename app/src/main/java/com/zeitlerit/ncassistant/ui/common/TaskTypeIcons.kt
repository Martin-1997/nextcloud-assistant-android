package com.zeitlerit.ncassistant.ui.common

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.ShortText
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Summarize
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material.icons.filled.Title
import androidx.compose.material.icons.filled.Transform
import androidx.compose.material.icons.filled.Translate
import androidx.compose.ui.graphics.vector.ImageVector
import com.zeitlerit.ncassistant.domain.TaskType

/** Icons matching the ones the web Assistant uses for the core task types. */
fun TaskType.icon(): ImageVector =
    when {
        isChat -> Icons.AutoMirrored.Filled.Chat
        id == "core:text2text:summary" -> Icons.Default.Summarize
        id == "core:text2text:headline" -> Icons.Default.Title
        id == "core:text2text:topics" -> Icons.Default.Tag
        id == "core:text2text:translate" -> Icons.Default.Translate
        id == "core:text2text:reformulation" -> Icons.Default.Transform
        id == "core:text2text:simplification" -> Icons.AutoMirrored.Filled.ShortText
        id == "core:contextwrite" -> Icons.Default.EditNote
        id == "core:text2image" -> Icons.Default.Image
        id == "assistant:text2sticker" -> Icons.Default.EmojiEmotions
        id == "core:audio2text" -> Icons.Default.Mic
        id == "core:text2speech" -> Icons.Default.RecordVoiceOver
        else -> Icons.Default.AutoAwesome
    }
