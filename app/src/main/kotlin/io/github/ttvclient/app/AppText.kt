package io.github.ttvclient.app

import android.content.Context
import android.content.res.Configuration
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

/** The languages the app ships. [SYSTEM] follows the TV's language and falls back to English. */
enum class Language(val code: String?, @StringRes val labelRes: Int) {
    SYSTEM(null, R.string.language_system),
    ENGLISH("en", R.string.language_english),
    SPANISH("es", R.string.language_spanish),
}

/**
 * Every user-facing string goes through [t] and [tp]. They read a Compose state, so switching the
 * language in Settings recomposes the visible screen without recreating the activity.
 */
object AppText {
    private lateinit var app: Context
    private var localized by mutableStateOf<Context?>(null)

    val locale: Locale get() = (localized ?: app).resources.configuration.locales[0]

    fun init(context: Context, language: Language) {
        app = context.applicationContext
        use(language)
    }

    fun use(language: Language) {
        localized = language.code?.let { code ->
            app.createConfigurationContext(Configuration(app.resources.configuration).apply { setLocale(Locale(code)) })
        } ?: app
    }

    fun string(@StringRes id: Int, vararg args: Any): String = (localized ?: app).getString(id, *args)

    fun plural(@PluralsRes id: Int, quantity: Int, vararg args: Any): String =
        (localized ?: app).resources.getQuantityString(id, quantity, *args)
}

fun t(@StringRes id: Int, vararg args: Any): String = AppText.string(id, *args)

/** Plural string; [n] picks the form and is the first format argument unless [args] are given. */
fun tp(@PluralsRes id: Int, n: Int, vararg args: Any): String =
    AppText.plural(id, n, *(if (args.isEmpty()) arrayOf<Any>(n) else args))
