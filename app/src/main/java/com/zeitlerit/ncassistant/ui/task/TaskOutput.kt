package com.zeitlerit.ncassistant.ui.task

import android.content.ClipData
import android.content.Intent
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.zeitlerit.ncassistant.R
import com.zeitlerit.ncassistant.domain.ShapeField
import com.zeitlerit.ncassistant.domain.ShapeType
import com.zeitlerit.ncassistant.domain.Task
import com.zeitlerit.ncassistant.domain.displayText
import com.zeitlerit.ncassistant.domain.fileIds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Callbacks for output-file actions. */
class OutputActions(
    val loadPreview: suspend (taskId: Long, fileId: Long) -> ByteArray?,
    val open: (taskId: Long, fileId: Long) -> Unit,
    val share: (taskId: Long, fileId: Long) -> Unit,
    val saveToNextcloud: (taskId: Long, fileId: Long) -> Unit,
    val shareLink: (taskId: Long, fileId: Long) -> Unit,
)

/** Renders every output of a finished task according to its shape type. */
@Composable
fun TaskOutputs(
    task: Task,
    outputs: List<ShapeField>,
    actions: OutputActions,
) {
    // Fall back to the raw output keys if the type description has none (e.g. a removed provider).
    val fields =
        outputs.filter { task.output.containsKey(it.key) }.ifEmpty {
            task.output.keys.map { ShapeField(it, it, "", ShapeType.Text) }
        }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        fields.forEach { field ->
            val value = task.output[field.key] ?: return@forEach
            if (fields.size > 1) Text(field.name, style = MaterialTheme.typography.labelLarge)
            if (field.type.isFile) {
                FileOutputs(task.id, field.type, value.fileIds(), actions)
            } else {
                TextOutput(value.displayText())
            }
        }
    }
}

@Composable
fun TextOutput(text: String) {
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Column {
        SelectionContainer {
            Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.testTag("task-output"))
        }
        Row {
            IconButton(onClick = {
                scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Assistant", text))) }
            }) {
                Icon(Icons.Default.ContentCopy, stringResource(R.string.copy))
            }
            IconButton(onClick = {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                context.startActivity(Intent.createChooser(send, null))
            }) {
                Icon(Icons.Default.Share, stringResource(R.string.share))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FileOutputs(
    taskId: Long,
    type: ShapeType,
    fileIds: List<Long>,
    actions: OutputActions,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        fileIds.forEach { fileId ->
            OutlinedCard(Modifier.widthIn(max = 320.dp)) {
                Column(Modifier.padding(8.dp)) {
                    if (type.elementType == ShapeType.Image) {
                        ImagePreview(taskId, fileId, actions)
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.InsertDriveFile, null)
                            Text(
                                stringResource(R.string.output_file, fileId),
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                    }
                    Row {
                        IconButton(
                            onClick = { actions.open(taskId, fileId) },
                        ) { Icon(Icons.Default.OpenInNew, stringResource(R.string.open)) }
                        IconButton(
                            onClick = { actions.share(taskId, fileId) },
                        ) { Icon(Icons.Default.Share, stringResource(R.string.share)) }
                        IconButton(onClick = { actions.saveToNextcloud(taskId, fileId) }) {
                            Icon(Icons.Default.CloudUpload, stringResource(R.string.save_to_nextcloud))
                        }
                        IconButton(
                            onClick = { actions.shareLink(taskId, fileId) },
                        ) { Icon(Icons.Default.Link, stringResource(R.string.copy_share_link)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ImagePreview(
    taskId: Long,
    fileId: Long,
    actions: OutputActions,
) {
    var bitmap by remember(taskId, fileId) { mutableStateOf<ImageBitmap?>(null) }
    var failed by remember(taskId, fileId) { mutableStateOf(false) }
    LaunchedEffect(taskId, fileId) {
        val bytes = actions.loadPreview(taskId, fileId)
        bitmap =
            bytes?.let {
                withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
            }
        failed = bitmap == null
    }
    Box(Modifier.size(280.dp).heightIn(max = 280.dp), contentAlignment = Alignment.Center) {
        val current = bitmap
        when {
            current != null ->
                Image(
                    current,
                    contentDescription = stringResource(R.string.generated_image),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth(),
                )
            failed -> Icon(Icons.Default.InsertDriveFile, null, Modifier.size(48.dp))
            else -> CircularProgressIndicator()
        }
    }
}
