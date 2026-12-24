// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import de.schliweb.ringabell.core.Formats
import de.schliweb.ringabell.core.Language

/** Which language the app speaks. From Android 13 on the system keeps the choice, before that the app does. */
object Tongue {
    private const val CHOSEN = "language"
    private val bySystem = Build.VERSION.SDK_INT >= 33

    // Open before the first unlocking: a reminder may ring then.
    private fun settings(context: Context) =
        context.createDeviceProtectedStorageContext().getSharedPreferences("language", Context.MODE_PRIVATE)

    /** Null: like the phone. */
    fun chosen(context: Context): Language? = when {
        !bySystem -> settings(context).getString(CHOSEN, null)?.let(Language::of)
        else -> context.getSystemService(LocaleManager::class.java).applicationLocales
            .takeUnless { it.isEmpty }?.let { Language.of(it[0].language) }
    }

    /** Returns whether the caller has to start its screen again; otherwise the system does. */
    fun choose(context: Context, language: Language?): Boolean {
        if (bySystem) {
            context.getSystemService(LocaleManager::class.java).applicationLocales =
                if (language == null) LocaleList.getEmptyLocaleList() else LocaleList(language.locale)
            return false
        }
        settings(context).edit().putString(CHOSEN, language?.code).commit()
        return true
    }

    /** [context] with texts in the chosen language. */
    fun wrap(context: Context): Context {
        val chosen = if (bySystem) null else chosen(context)
        if (chosen == null) return context
        val configuration = Configuration(context.resources.configuration)
        configuration.setLocales(LocaleList(chosen.locale))
        return context.createConfigurationContext(configuration)
    }

    /** The language of the texts, so that the app understands what it speaks. */
    fun of(context: Context): Language = Language.of(wrap(context).getString(R.string.language))

    fun formats(context: Context) = Formats(of(context), twelve = !DateFormat.is24HourFormat(context))
}

private val LocalFormats = staticCompositionLocalOf<Formats> { error("outside of Look") }

/** How days and times are written on this screen. */
val formats: Formats @Composable get() = LocalFormats.current

@Composable
fun WithFormats(content: @Composable () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.CompositionLocalProvider(LocalFormats provides Tongue.formats(context), content = content)
}
