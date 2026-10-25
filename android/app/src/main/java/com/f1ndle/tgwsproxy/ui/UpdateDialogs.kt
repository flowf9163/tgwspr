package com.f1ndle.tgwsproxy.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.f1ndle.tgwsproxy.R
import com.f1ndle.tgwsproxy.UpdateUiState
import com.f1ndle.tgwsproxy.UpdateViewModel
import java.util.Locale

@Composable
fun UpdateDialogs(viewModel: UpdateViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val colors = LocalAppColors.current

    when (val current = state) {
        is UpdateUiState.Available -> {
            val mandatory = current.info.mandatory
            AlertDialog(
                onDismissRequest = { if (!mandatory) viewModel.dismiss() },
                containerColor = colors.surface,
                titleContentColor = colors.textPrimary,
                textContentColor = colors.textSecondary,
                title = {
                    Text(
                        text = stringResource(
                            R.string.update_available_title,
                            current.info.version,
                        ),
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                text = {
                    Column(
                        modifier = Modifier
                            .heightIn(max = 320.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        if (current.info.notes.isNotBlank()) {
                            Text(
                                text = current.info.notes,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Spacer(Modifier.height(12.dp))
                        }
                        Text(
                            text = stringResource(
                                R.string.update_size,
                                formatBytes(current.info.artifact.size),
                            ),
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                            color = colors.textMuted,
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = viewModel::download) {
                        Text(stringResource(R.string.update_now))
                    }
                },
                dismissButton = if (mandatory) {
                    null
                } else {
                    {
                        TextButton(onClick = viewModel::dismiss) {
                            Text(stringResource(R.string.update_later))
                        }
                    }
                },
            )
        }

        is UpdateUiState.Downloading -> {
            AlertDialog(
                onDismissRequest = { },
                containerColor = colors.surface,
                titleContentColor = colors.textPrimary,
                textContentColor = colors.textSecondary,
                title = {
                    Text(
                        text = stringResource(R.string.update_downloading_title),
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                text = {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        LinearProgressIndicator(
                            progress = { current.percent / 100f },
                            modifier = Modifier.fillMaxWidth(),
                            color = colors.accent,
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = if (current.total > 0) {
                                "${current.percent}% · " +
                                    "${formatBytes(current.downloaded)} / " +
                                    formatBytes(current.total)
                            } else {
                                "${current.percent}%"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                        )
                    }
                },
                confirmButton = {},
            )
        }

        is UpdateUiState.Ready -> {
            AlertDialog(
                onDismissRequest = viewModel::dismiss,
                containerColor = colors.surface,
                titleContentColor = colors.textPrimary,
                textContentColor = colors.textSecondary,
                title = {
                    Text(
                        text = stringResource(R.string.update_ready_title),
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                text = {
                    Text(
                        text = stringResource(
                            R.string.update_ready_text,
                            current.info.version,
                            formatBytes(current.info.artifact.size),
                        ),
                    )
                },
                confirmButton = {
                    TextButton(onClick = viewModel::install) {
                        Text(stringResource(R.string.update_install))
                    }
                },
                dismissButton = {
                    TextButton(onClick = viewModel::dismiss) {
                        Text(stringResource(R.string.update_later))
                    }
                },
            )
        }

        is UpdateUiState.PermissionRequired -> {
            AlertDialog(
                onDismissRequest = viewModel::dismiss,
                containerColor = colors.surface,
                titleContentColor = colors.textPrimary,
                textContentColor = colors.textSecondary,
                title = {
                    Text(
                        text = stringResource(R.string.update_permission_title),
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                text = { Text(stringResource(R.string.update_permission_text)) },
                confirmButton = {
                    TextButton(onClick = viewModel::openInstallPermissionSettings) {
                        Text(stringResource(R.string.update_open_settings))
                    }
                },
                dismissButton = {
                    TextButton(onClick = viewModel::dismiss) {
                        Text(stringResource(R.string.update_cancel))
                    }
                },
            )
        }

        is UpdateUiState.UpToDate -> {
            AlertDialog(
                onDismissRequest = viewModel::dismiss,
                containerColor = colors.surface,
                titleContentColor = colors.textPrimary,
                textContentColor = colors.textSecondary,
                title = {
                    Text(
                        text = stringResource(R.string.update_up_to_date_title),
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                text = { Text(stringResource(R.string.update_up_to_date_text)) },
                confirmButton = {
                    TextButton(onClick = viewModel::dismiss) {
                        Text(stringResource(R.string.update_ok))
                    }
                },
            )
        }

        is UpdateUiState.Error -> {
            AlertDialog(
                onDismissRequest = viewModel::dismiss,
                containerColor = colors.surface,
                titleContentColor = colors.textPrimary,
                textContentColor = colors.textSecondary,
                title = {
                    Text(
                        text = stringResource(R.string.update_error_title),
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                text = { Text(current.message) },
                confirmButton = {
                    TextButton(onClick = viewModel::dismiss) {
                        Text(stringResource(R.string.update_ok))
                    }
                },
            )
        }

        UpdateUiState.Checking, UpdateUiState.Idle -> Unit
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0) return "—"
    val units = arrayOf("Б", "КБ", "МБ", "ГБ")
    var value = bytes.toDouble()
    var index = 0
    while (value >= 1024 && index < units.lastIndex) {
        value /= 1024
        index++
    }
    val pattern = if (index == 0) "%.0f %s" else "%.1f %s"
    return String.format(Locale.US, pattern, value, units[index])
}
