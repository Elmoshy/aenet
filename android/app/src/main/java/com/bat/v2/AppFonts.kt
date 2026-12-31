package com.bat.v2

import android.content.Context
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat

/** Locale-qualified font aliases keep Arabic copy in Almarai and numeric/Latin values in Archivo. */
object AppFonts {
    fun body(context: Context): Typeface? = ResourcesCompat.getFont(context, R.font.app_body)
    fun display(context: Context): Typeface? = ResourcesCompat.getFont(context, R.font.app_display)
    fun value(context: Context): Typeface? = ResourcesCompat.getFont(context, R.font.app_value)
}
