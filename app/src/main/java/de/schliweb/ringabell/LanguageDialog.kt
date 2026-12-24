// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import de.schliweb.ringabell.core.Language

/** What the app speaks and understands. */
@Composable
fun LanguageDialog(onDismiss: () -> Unit) {
    val activity = LocalActivity.current ?: return
    val chosen = Tongue.chosen(activity)
    val choices = listOf(null to R.string.like_the_phone, Language.GERMAN to R.string.german, Language.ENGLISH to R.string.english)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.menu_language)) },
        text = {
            Column(Modifier.selectableGroup()) {
                for ((language, name) in choices) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(language == chosen, role = Role.RadioButton) {
                            onDismiss()
                            if (language != chosen && Tongue.choose(activity, language)) {
                                (activity.application as RingABell).rename()
                                activity.recreate()
                            }
                        },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(language == chosen, onClick = null)
                        Text(stringResource(name), Modifier.padding(start = 12.dp))
                    }
                }
            }
        },
        confirmButton = { MainButton(stringResource(R.string.close), onClick = onDismiss) },
    )
}
