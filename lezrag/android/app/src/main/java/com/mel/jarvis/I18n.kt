package com.mel.jarvis

import android.content.Context
import android.content.Intent
import androidx.compose.ui.unit.LayoutDirection
import java.util.Locale
import kotlin.system.exitProcess

/**
 * The app's language: English by default, Arabic when the owner switches it in Settings. Read once
 * when the process starts (enum labels and the like are built then), so switching restarts the app.
 * The same choice is sent to the server, which then writes notifications and answers in it too.
 */
object Lang {
    @Volatile var code = "en"; private set
    val ar get() = code == "ar"
    val dir get() = if (ar) LayoutDirection.Rtl else LayoutDirection.Ltr
    val locale: Locale get() = if (ar) Locale("ar") else Locale.US
    val speech get() = if (ar) "ar-SA" else "en-US"

    fun init(ctx: Context) {
        code = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("lang", "en") ?: "en"
    }

    /** Saves the choice and restarts the app so every screen is rebuilt in it. */
    fun switchTo(ctx: Context, value: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("lang", value).commit()
        val start = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)!!
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        ctx.startActivity(start)
        exitProcess(0)
    }

    private const val PREFS = "lezrag_lang"
}

/** The English text, or the Arabic one when the app is in Arabic. */
fun tr(en: String, ar: String): String = if (Lang.ar) ar else en
