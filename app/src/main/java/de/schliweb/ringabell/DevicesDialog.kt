// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.schliweb.ringabell.core.SHORTEST_PASSWORD
import kotlinx.coroutines.launch

/** The folder that several devices share. */
@Composable
fun DevicesDialog(model: ListenViewModel, onDismiss: () -> Unit) {
    val state by FolderSync.state.collectAsStateWithLifecycle()
    val choose = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { folder: Uri? ->
        if (folder != null) model.syncWith(folder)
    }
    var password by rememberSaveable { mutableStateOf(false) }
    if (password) PasswordDialog(state.sealed) { password = false }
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
                state.locked?.let { Notice(stringResource(if (state.sealed) R.string.sync_locked_other else R.string.sync_locked, it)) }
                state.unsealed?.let { Notice(stringResource(R.string.sync_unsealed, it)) }
                if (state.folder != null) Caption(stringResource(if (state.sealed) R.string.sync_sealed else R.string.sync_not_sealed))
                if (state.failed) Notice(stringResource(R.string.sync_failed))
                PlainButton(stringResource(R.string.sync_choose)) { choose.launch(null) }
                if (state.folder != null) {
                    PlainButton(stringResource(R.string.sync_password)) { password = true }
                    PlainButton(stringResource(R.string.sync_stop)) { model.syncWith(null) }
                }
            }
        },
        confirmButton = { MainButton(stringResource(R.string.close), onClick = onDismiss) },
    )
}

/** The password that seals what goes into the folder. */
@Composable
private fun PasswordDialog(sealed: Boolean, onDismiss: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    fun protect(password: String?) {
        busy = true
        wrong = null
        scope.launch {
            wrong = when (FolderSync.protect(context, password)) {
                null -> return@launch onDismiss()
                FolderSync.Refused.NO_FOLDER -> R.string.password_no_folder
                FolderSync.Refused.OTHER_PASSWORD -> R.string.password_other
                FolderSync.Refused.UNREACHABLE -> R.string.sync_failed
            }
            busy = false
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.password_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.password_explained))
                for ((value, label, set) in listOf(
                    Triple(first, R.string.password, { it: String -> first = it }),
                    Triple(second, R.string.password_again, { it: String -> second = it }),
                )) {
                    OutlinedTextField(
                        value, set, Modifier.fillMaxWidth(), enabled = !busy, singleLine = true,
                        label = { Text(stringResource(label)) },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    )
                }
                wrong?.let { Notice(if (it == R.string.password_short) stringResource(it, SHORTEST_PASSWORD) else stringResource(it)) }
                if (busy) Caption(stringResource(R.string.password_busy))
                if (sealed && !busy) PlainButton(stringResource(R.string.password_stop)) { protect(null) }
            }
        },
        confirmButton = {
            MainButton(stringResource(R.string.password_seal)) {
                when {
                    busy -> Unit
                    first.length < SHORTEST_PASSWORD -> wrong = R.string.password_short
                    first != second -> wrong = R.string.password_different
                    else -> protect(first)
                }
            }
        },
        dismissButton = { PlainButton(stringResource(R.string.cancel), onClick = onDismiss) },
    )
}
