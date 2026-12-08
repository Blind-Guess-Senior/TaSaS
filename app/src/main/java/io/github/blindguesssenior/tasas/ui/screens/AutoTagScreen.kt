package io.github.blindguesssenior.tasas.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.blindguesssenior.tasas.R
import io.github.blindguesssenior.tasas.data.automation.AutoTagEngine
import io.github.blindguesssenior.tasas.data.local.entity.AutoTagRuleEntity

private val GUI_FIELDS = listOf("EXT", "NAME", "NAME_REGEX", "PATH", "PATH_REGEX", "MIME", "SIZE_GT")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutoTagScreen(
    workspaceName: String,
    rules: List<AutoTagRuleEntity>,
    onNavigateBack: () -> Unit,
    onSaveRule: (AutoTagRuleEntity) -> Unit,
    onSetEnabled: (Long, Boolean) -> Unit,
    onDeleteRule: (Long) -> Unit,
    onApplyNow: () -> Unit
) {
    var editingRule by remember { mutableStateOf<AutoTagRuleEntity?>(null) }
    var isCreating by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.auto_tag_title, workspaceName),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back)
                        )
                    }
                },
                actions = {
                    if (rules.isNotEmpty()) {
                        IconButton(onClick = onApplyNow) {
                            Icon(
                                Icons.Default.PlayArrow,
                                contentDescription = stringResource(R.string.auto_tag_apply_now)
                            )
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    editingRule = AutoTagRuleEntity(
                        workspaceId = 0L,
                        name = "",
                        isScript = false,
                        matchField = "EXT",
                        matchPattern = "",
                        tagNames = ""
                    )
                    isCreating = true
                }
            ) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = stringResource(R.string.auto_tag_add)
                )
            }
        }
    ) { innerPadding ->
        if (rules.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.auto_tag_empty),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(rules, key = { it.id }) { rule ->
                    AutoTagRuleCard(
                        rule = rule,
                        onEdit = {
                            editingRule = rule
                            isCreating = false
                        },
                        onSetEnabled = { onSetEnabled(rule.id, it) },
                        onDelete = { onDeleteRule(rule.id) }
                    )
                }
            }
        }
    }

    editingRule?.let { initial ->
        AutoTagRuleDialog(
            initial = initial,
            isNew = isCreating,
            onDismiss = { editingRule = null },
            onSave = { updated ->
                onSaveRule(updated)
                editingRule = null
            }
        )
    }
}

@Composable
private fun AutoTagRuleCard(
    rule: AutoTagRuleEntity,
    onEdit: () -> Unit,
    onSetEnabled: (Boolean) -> Unit,
    onDelete: () -> Unit
) {
    val summary = if (rule.isScript) {
        rule.scriptBody.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith("#") }.orEmpty()
    } else {
        "${rule.matchField.lowercase()}: ${rule.matchPattern} → ${rule.tagNames}"
    }

    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onEdit)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = if (rule.isScript) Icons.Default.Code else Icons.Default.Tune,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = rule.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (summary.isNotBlank()) {
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Switch(
                checked = rule.enabled,
                onCheckedChange = onSetEnabled
            )
            IconButton(onClick = onDelete) {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = stringResource(R.string.action_delete),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AutoTagRuleDialog(
    initial: AutoTagRuleEntity,
    isNew: Boolean,
    onDismiss: () -> Unit,
    onSave: (AutoTagRuleEntity) -> Unit
) {
    var name by remember(initial) { mutableStateOf(initial.name) }
    var isScript by remember(initial) { mutableStateOf(initial.isScript) }
    var matchField by remember(initial) { mutableStateOf(initial.matchField.ifBlank { "EXT" }) }
    var matchPattern by remember(initial) { mutableStateOf(initial.matchPattern) }
    var tagNames by remember(initial) { mutableStateOf(initial.tagNames) }
    var scriptBody by remember(initial) { mutableStateOf(initial.scriptBody) }

    val isRegexField = matchField == "NAME_REGEX" || matchField == "PATH_REGEX"
    val regexError = remember(isScript, isRegexField, matchPattern) {
        if (!isScript && isRegexField && matchPattern.isNotBlank()) {
            AutoTagEngine.validateRegex(matchPattern)
        } else {
            null
        }
    }
    val scriptError = remember(isScript, scriptBody) {
        if (isScript && scriptBody.isNotBlank()) AutoTagEngine.validateScript(scriptBody) else null
    }
    val canSave = name.trim().isNotEmpty() && if (isScript) {
        scriptBody.isNotBlank() && scriptError == null
    } else {
        matchPattern.trim().isNotEmpty() && tagNames.trim().isNotEmpty() && regexError == null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (isNew) R.string.auto_tag_add else R.string.auto_tag_edit_rule
                )
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !isScript,
                        onClick = { isScript = false },
                        label = { Text(stringResource(R.string.auto_tag_add_gui)) }
                    )
                    FilterChip(
                        selected = isScript,
                        onClick = { isScript = true },
                        label = { Text(stringResource(R.string.auto_tag_add_script)) }
                    )
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.auto_tag_rule_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (!isScript) {
                    Text(
                        text = stringResource(R.string.auto_tag_match_field),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        GUI_FIELDS.forEach { field ->
                            FilterChip(
                                selected = matchField == field,
                                onClick = { matchField = field },
                                label = { Text(stringResource(fieldLabelRes(field))) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = matchPattern,
                        onValueChange = { matchPattern = it },
                        label = { Text(stringResource(R.string.auto_tag_pattern)) },
                        placeholder = { Text(fieldPlaceholder(matchField)) },
                        isError = regexError != null,
                        supportingText = regexError?.let { err -> { Text(err) } },
                        textStyle = if (isRegexField) {
                            TextStyle(fontFamily = FontFamily.Monospace)
                        } else {
                            MaterialTheme.typography.bodyLarge
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = tagNames,
                        onValueChange = { tagNames = it },
                        label = { Text(stringResource(R.string.auto_tag_tags)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    OutlinedTextField(
                        value = scriptBody,
                        onValueChange = { scriptBody = it },
                        label = { Text(stringResource(R.string.auto_tag_script)) },
                        placeholder = { Text(stringResource(R.string.auto_tag_script_placeholder)) },
                        isError = scriptError != null,
                        supportingText = scriptError?.let { err -> { Text(err) } },
                        textStyle = TextStyle(fontFamily = FontFamily.Monospace),
                        minLines = 4,
                        maxLines = 8,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = canSave,
                onClick = {
                    onSave(
                        initial.copy(
                            name = name.trim(),
                            isScript = isScript,
                            matchField = matchField,
                            matchPattern = matchPattern.trim(),
                            tagNames = tagNames.trim(),
                            scriptBody = scriptBody
                        )
                    )
                }
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

private fun fieldLabelRes(field: String): Int = when (field) {
    "EXT" -> R.string.auto_tag_field_ext
    "NAME" -> R.string.auto_tag_field_name
    "NAME_REGEX" -> R.string.auto_tag_field_name_regex
    "PATH" -> R.string.auto_tag_field_path
    "PATH_REGEX" -> R.string.auto_tag_field_path_regex
    "MIME" -> R.string.auto_tag_field_mime
    "SIZE_GT" -> R.string.auto_tag_field_size_gt
    else -> R.string.auto_tag_field_ext
}

private fun fieldPlaceholder(field: String): String = when (field) {
    "EXT" -> "jpg, png"
    "NAME" -> "Screenshot"
    "NAME_REGEX" -> "^\\[([^\\]]+)\\]"
    "PATH" -> "/DCIM/Camera"
    "PATH_REGEX" -> "/202[0-9]/"
    "MIME" -> "video/"
    "SIZE_GT" -> "50"
    else -> ""
}
