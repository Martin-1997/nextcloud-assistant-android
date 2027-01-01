package com.zeitlerit.ncassistant.ui.task

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.zeitlerit.ncassistant.R
import com.zeitlerit.ncassistant.domain.FieldValue
import com.zeitlerit.ncassistant.domain.ShapeField
import com.zeitlerit.ncassistant.domain.ShapeType

/** Callbacks a field needs from the ViewModel. */
class FieldActions(
    val onValue: (String, FieldValue) -> Unit,
    val onAddFiles: (String, List<Uri>) -> Unit,
    val onRemoveFile: (String, com.zeitlerit.ncassistant.domain.UploadedFile) -> Unit,
    val onImportText: (String, Uri) -> Unit,
    val onStartRecording: (String) -> Unit,
    val onStopRecording: () -> Unit,
)

@Composable
fun TaskField(
    field: ShapeField,
    value: FieldValue,
    isInvalid: Boolean,
    isBusy: Boolean,
    isRecording: Boolean,
    actions: FieldActions,
    modifier: Modifier = Modifier,
    /** Audio fields: start recording without a tap, once; [onAutoRecord] is called when it was handled. */
    autoRecord: Boolean = false,
    onAutoRecord: () -> Unit = {},
) {
    Column(modifier.fillMaxWidth().testTag("field-${field.key}")) {
        when {
            field.type.isFile ->
                FileField(
                    field,
                    value as? FieldValue.Files ?: FieldValue.Files(),
                    isInvalid,
                    isBusy,
                    isRecording,
                    actions,
                    autoRecord,
                    onAutoRecord,
                )
            field.type == ShapeType.Enum ->
                EnumField(field, (value as? FieldValue.Text)?.value.orEmpty(), isInvalid) {
                    actions.onValue(field.key, FieldValue.Text(it))
                }
            field.type.isList ->
                TextListField(
                    field,
                    value as? FieldValue.Texts ?: FieldValue.Texts(),
                    isInvalid,
                ) { actions.onValue(field.key, it) }
            else -> TextField(field, (value as? FieldValue.Text)?.value.orEmpty(), isInvalid, isBusy, actions)
        }
        if (field.description.isNotBlank() && field.description != field.name) {
            Text(
                field.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, top = 2.dp),
            )
        }
    }
}

private fun ShapeField.label(): String = if (optional) name else "$name *"

@Composable
private fun TextField(
    field: ShapeField,
    value: String,
    isInvalid: Boolean,
    isBusy: Boolean,
    actions: FieldActions,
) {
    val isNumber = field.type == ShapeType.Number
    val importLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let { actions.onImportText(field.key, it) }
        }
    OutlinedTextField(
        value = value,
        onValueChange = { actions.onValue(field.key, FieldValue.Text(it)) },
        label = { Text(field.label()) },
        isError = isInvalid,
        singleLine = isNumber,
        minLines = if (isNumber) 1 else 3,
        maxLines = if (isNumber) 1 else 12,
        keyboardOptions = if (isNumber) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default,
        trailingIcon =
            if (isNumber) {
                null
            } else {
                {
                    if (isBusy) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        IconButton(onClick = { importLauncher.launch(arrayOf("text/*", "application/pdf", "application/*")) }) {
                            Icon(Icons.Default.UploadFile, stringResource(R.string.import_text_from_file))
                        }
                    }
                }
            },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun EnumField(
    field: ShapeField,
    value: String,
    isInvalid: Boolean,
    onValue: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedName = field.enumOptions.firstOrNull { it.value == value }?.name ?: value
    Box {
        OutlinedTextField(
            value = selectedName,
            onValueChange = {},
            readOnly = true,
            label = { Text(field.label()) },
            isError = isInvalid,
            trailingIcon = {
                IconButton(onClick = { expanded = true }) {
                    Icon(Icons.Default.ArrowDropDown, stringResource(R.string.more))
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        // Transparent overlay so a tap anywhere on the read-only field opens the menu.
        Box(Modifier.matchParentSize().clickable { expanded = true })
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            field.enumOptions.forEach { option ->
                DropdownMenuItem(text = { Text(option.name) }, onClick = {
                    onValue(option.value)
                    expanded = false
                })
            }
        }
    }
}

@Composable
private fun TextListField(
    field: ShapeField,
    value: FieldValue.Texts,
    isInvalid: Boolean,
    onValue: (FieldValue.Texts) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(field.label(), style = MaterialTheme.typography.labelLarge)
        value.values.forEachIndexed { index, item ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = item,
                    onValueChange = { new -> onValue(FieldValue.Texts(value.values.toMutableList().also { it[index] = new })) },
                    isError = isInvalid,
                    keyboardOptions =
                        if (field.type ==
                            ShapeType.ListOfNumbers
                        ) {
                            KeyboardOptions(keyboardType = KeyboardType.Decimal)
                        } else {
                            KeyboardOptions.Default
                        },
                    modifier = Modifier.weight(1f),
                )
                if (value.values.size > 1) {
                    IconButton(onClick = { onValue(FieldValue.Texts(value.values.filterIndexed { i, _ -> i != index })) }) {
                        Icon(Icons.Default.Close, stringResource(R.string.remove))
                    }
                }
            }
        }
        TextButton(onClick = { onValue(FieldValue.Texts(value.values + "")) }) {
            Icon(Icons.Default.Add, null)
            Text(stringResource(R.string.add_item))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FileField(
    field: ShapeField,
    value: FieldValue.Files,
    isInvalid: Boolean,
    isBusy: Boolean,
    isRecording: Boolean,
    actions: FieldActions,
    autoRecord: Boolean,
    onAutoRecord: () -> Unit,
) {
    val context = LocalContext.current
    val single =
        rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            uri?.let { actions.onAddFiles(field.key, listOf(it)) }
        }
    val multiple =
        rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
            actions.onAddFiles(field.key, uris)
        }
    var micDenied by androidx.compose.runtime.saveable
        .rememberSaveable { mutableStateOf<Boolean?>(null) }
    val micPermission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                actions.onStartRecording(field.key)
            } else {
                // No rationale after a denial means "don't ask again": only the settings can help.
                val activity = context.findActivity()
                micDenied =
                    activity == null ||
                    !androidx.core.app.ActivityCompat.shouldShowRequestPermissionRationale(
                        activity,
                        android.Manifest.permission.RECORD_AUDIO,
                    )
            }
        }
    micDenied?.let { permanent ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { micDenied = null },
            text = { Text(stringResource(if (permanent) R.string.mic_permission_settings else R.string.mic_permission_denied)) },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    micDenied = null
                    if (permanent) {
                        context.startActivity(
                            android.content.Intent(
                                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                android.net.Uri.fromParts("package", context.packageName, null),
                            ),
                        )
                    }
                }) { Text(stringResource(if (permanent) R.string.open_settings else android.R.string.ok)) }
            },
            dismissButton =
                if (permanent) {
                    { androidx.compose.material3.TextButton(onClick = { micDenied = null }) { Text(stringResource(R.string.cancel)) } }
                } else {
                    null
                },
        )
    }
    val isAudio = field.type.elementType == ShapeType.Audio

    fun record() {
        val permission = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
        if (permission == PackageManager.PERMISSION_GRANTED) {
            actions.onStartRecording(field.key)
        } else {
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    LaunchedEffect(autoRecord) {
        if (!autoRecord) return@LaunchedEffect
        onAutoRecord()
        if (isAudio && !isRecording && !isBusy) record()
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            field.label(),
            style = MaterialTheme.typography.labelLarge,
            color = if (isInvalid) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            value.files.forEach { file ->
                InputChip(
                    selected = false,
                    onClick = {},
                    label = { Text(file.name) },
                    trailingIcon = {
                        IconButton(onClick = { actions.onRemoveFile(field.key, file) }, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Default.Close, stringResource(R.string.remove), Modifier.size(16.dp))
                        }
                    },
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(
                onClick = { if (field.type.isList) multiple.launch(field.type.mimeFilter) else single.launch(field.type.mimeFilter) },
                enabled = !isBusy && !isRecording,
            ) {
                Icon(Icons.Default.AttachFile, null)
                Text(stringResource(if (field.type.isList) R.string.choose_files else R.string.choose_file))
            }
            if (isAudio) {
                OutlinedButton(
                    onClick = {
                        when {
                            isRecording -> actions.onStopRecording()
                            else -> record()
                        }
                    },
                    enabled = !isBusy,
                ) {
                    Icon(if (isRecording) Icons.Default.Stop else Icons.Default.Mic, null)
                    Text(stringResource(if (isRecording) R.string.stop_recording else R.string.record))
                }
            }
            if (isBusy) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
        }
    }
}

private tailrec fun android.content.Context.findActivity(): android.app.Activity? =
    when (this) {
        is android.app.Activity -> this
        is android.content.ContextWrapper -> baseContext.findActivity()
        else -> null
    }
