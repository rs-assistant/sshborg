package com.sshborg.ui.keys

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.DialogProperties
import android.content.ClipData
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sshborg.R
import com.sshborg.data.db.SshKeyEntity
import com.sshborg.ui.common.monoFont

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KeysScreen(onBack: () -> Unit, vm: KeysViewModel = viewModel()) {
    val keys by vm.keys.collectAsState()
    var showGenerateDialog by remember { mutableStateOf(false) }
    var keyToDelete by remember { mutableStateOf<SshKeyEntity?>(null) }
    var keyToRename by remember { mutableStateOf<SshKeyEntity?>(null) }
    var expandedKeyId by remember { mutableStateOf<Long?>(null) }

    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val operationFailed = stringResource(R.string.error_unknown)
    val generationFailed = stringResource(R.string.keys_hardware_unavailable)
    var changingKeys by remember { mutableStateOf(false) }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.keys_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back))
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showGenerateDialog = true }) {
                Icon(Icons.Default.Add, stringResource(R.string.keys_generate_cd))
            }
        },
    ) { padding ->
        if (keys.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.keys_empty), style = MaterialTheme.typography.bodyLarge)
            }
        } else {
            LazyColumn(Modifier.fillMaxSize().padding(padding)) {
                items(keys, key = { it.id }) { key ->
                    KeyItem(
                        key = key,
                        expanded = expandedKeyId == key.id,
                        onExpand = { expandedKeyId = if (expandedKeyId == key.id) null else key.id },
                        onRename = { keyToRename = key },
                        onDelete = { keyToDelete = key },
                    )
                }
            }
        }
    }

    if (showGenerateDialog) {
        GenerateKeyDialog(
            generating = changingKeys,
            onGenerate = { label ->
                changingKeys = true
                vm.generateKey(label, onError = { error ->
                    changingKeys = false
                    scope.launch { snackbar.showSnackbar(error ?: generationFailed) }
                }) {
                    changingKeys = false
                    showGenerateDialog = false
                }
            },
            onDismiss = { if (!changingKeys) showGenerateDialog = false },
        )
    }

    keyToRename?.let { key ->
        RenameKeyDialog(
            currentLabel = key.label,
            onRename = { newLabel -> vm.renameKey(key, newLabel); keyToRename = null },
            onDismiss = { keyToRename = null },
        )
    }

    keyToDelete?.let { key ->
        AlertDialog(
            onDismissRequest = { keyToDelete = null },
            title = { Text(stringResource(R.string.keys_delete_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.keys_delete_message, key.label))
                    Text(stringResource(R.string.keys_delete_warning))
                }
            },
            confirmButton = {
                OutlinedButton(
                    enabled = !changingKeys,
                    onClick = {
                        changingKeys = true
                        vm.deleteKey(key, onError = { error ->
                            changingKeys = false
                            scope.launch { snackbar.showSnackbar(error ?: operationFailed) }
                        }) {
                            changingKeys = false
                            keyToDelete = null
                        }
                    },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    border = ButtonDefaults.outlinedButtonBorder(enabled = true).copy(brush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.error)),
                ) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { keyToDelete = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun KeyItem(
    key: SshKeyEntity,
    expanded: Boolean,
    onExpand: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var copied by remember { mutableStateOf(false) }

    Column {
        ListItem(
            headlineContent = { Text(key.label) },
            supportingContent = {
                Column {
                    Text(
                        key.keyType,
                        fontFamily = monoFont(),
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (key.signingKeyAlias == null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Default.Warning,
                                null,
                                Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.error,
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                stringResource(R.string.keys_hardware_legacy),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            },
            leadingContent = { Icon(Icons.Default.Key, null) },
            trailingContent = {
                Row {
                    IconButton(onClick = onExpand) {
                        Icon(
                            if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            stringResource(R.string.keys_show_public_key_cd)
                        )
                    }
                    IconButton(onClick = onRename) {
                        Icon(Icons.Default.Edit, stringResource(R.string.keys_rename_cd))
                    }
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Default.Delete, stringResource(R.string.keys_delete_cd))
                    }
                }
            },
        )
        if (expanded) {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = MaterialTheme.shapes.small,
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text(
                        stringResource(R.string.keys_public_key_label),
                        style = MaterialTheme.typography.labelSmall
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        key.publicKey,
                        fontFamily = monoFont(),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = {
                            scope.launch {
                                clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("", key.publicKey)))
                            }
                            copied = true
                        },
                        modifier = Modifier.align(Alignment.End),
                    ) {
                        Icon(Icons.Default.ContentCopy, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (copied) stringResource(R.string.action_copied)
                            else stringResource(R.string.action_copy)
                        )
                    }
                }
            }
        }
        HorizontalDivider(thickness = 0.5.dp)
    }
}

@Composable
private fun RenameKeyDialog(
    currentLabel: String,
    onRename: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var label by remember { mutableStateOf(currentLabel) }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.imePadding(),
        properties = DialogProperties(decorFitsSystemWindows = false),
        title = { Text(stringResource(R.string.keys_rename_title)) },
        text = {
            OutlinedTextField(
                value = label,
                onValueChange = { label = it },
                label = { Text(stringResource(R.string.keygen_field_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions.Default.copy(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                    onDone = {
                        focusManager.clearFocus()
                        if (label.isNotBlank()) onRename(label.trim())
                    }
                ),
            )
        },
        confirmButton = {
            OutlinedButton(
                onClick = { focusManager.clearFocus(); if (label.isNotBlank()) onRename(label.trim()) },
                enabled = label.isNotBlank(),
            ) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

@Composable
private fun GenerateKeyDialog(
    generating: Boolean,
    onGenerate: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var label by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.keygen_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.keys_hardware_generate))
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text(stringResource(R.string.keygen_field_label)) },
                    singleLine = true,
                    enabled = !generating,
                )
            }
        },
        confirmButton = {
            OutlinedButton(
                onClick = { onGenerate(label.trim().ifBlank { "ECDSA P-256" }) },
                enabled = !generating,
            ) { Text(stringResource(R.string.action_generate)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !generating) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}
