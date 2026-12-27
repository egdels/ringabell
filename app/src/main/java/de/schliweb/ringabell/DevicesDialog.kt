// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** The folder that several devices share. */
@Composable
fun DevicesDialog(model: ListenViewModel, onDismiss: () -> Unit) {
    val state by FolderSync.state.collectAsStateWithLifecycle()
    val choose = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { folder: Uri? ->
        if (folder != null) model.syncWith(folder)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sync_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.sync_explained))
                state.folder?.let { Text(stringResource(R.string.sync_folder, it)) }
                state.read?.let {
                    Caption(stringResource(R.string.sync_state, it.format(formats.time), state.others))
                }
                state.broken?.let { Notice(stringResource(R.string.sync_broken, it)) }
                state.newer?.let { Notice(stringResource(R.string.sync_newer, it)) }
                if (state.failed) Notice(stringResource(R.string.sync_failed))
                PlainButton(stringResource(R.string.sync_choose)) { choose.launch(null) }
                if (state.folder != null) {
                    PlainButton(stringResource(R.string.sync_stop)) { model.syncWith(null) }
                }
            }
        },
        confirmButton = { MainButton(stringResource(R.string.close), onClick = onDismiss) },
    )
}
