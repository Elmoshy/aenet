package com.bat.v2

import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat

/** App language follows the phone unless the user selects an app-specific locale. */
object LanguageSettings {
    private fun selectedIndex(): Int {
        val locales = AppCompatDelegate.getApplicationLocales()
        if (locales.isEmpty()) return 0
        return if (locales.get(0)?.language == "ar") 1 else 2
    }

    fun summary(context: android.content.Context): String = when (selectedIndex()) {
        1 -> context.getString(R.string.language_arabic)
        2 -> context.getString(R.string.language_english)
        else -> context.getString(R.string.language_auto)
    }

    fun show(activity: AppCompatActivity): AlertDialog {
        val choices = arrayOf(
            activity.getString(R.string.language_auto),
            activity.getString(R.string.language_arabic),
            activity.getString(R.string.language_english)
        )
        return AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.language_title)))
            .setSingleChoiceItems(choices, selectedIndex()) { dialog, which ->
                val locales = when (which) {
                    1 -> LocaleListCompat.forLanguageTags("ar")
                    2 -> LocaleListCompat.forLanguageTags("en")
                    else -> LocaleListCompat.getEmptyLocaleList()
                }
                AppCompatDelegate.setApplicationLocales(locales)
                dialog.dismiss()
            }
            .setNegativeButton(activity.getString(R.string.cancel), null)
            .show()
    }
}
