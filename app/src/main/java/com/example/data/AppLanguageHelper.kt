package com.example.data

import android.content.Context
import android.content.ContextWrapper
import android.content.res.AssetManager
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.text.TextUtils
import android.view.View
import androidx.compose.ui.unit.LayoutDirection
import java.util.Locale

data class SupportedLanguage(
    val tag: String,
    val nativeName: String,
    val englishName: String,
    val isRtl: Boolean = false
)

private class LocalizedContextWrapper(
    base: Context,
    private val localizedResContext: Context
) : ContextWrapper(base) {
    override fun getResources(): Resources = localizedResContext.resources
    override fun getAssets(): AssetManager = localizedResContext.assets
    override fun createConfigurationContext(overrideConfiguration: Configuration): Context {
        return LocalizedContextWrapper(
            base = baseContext,
            localizedResContext = localizedResContext.createConfigurationContext(overrideConfiguration)
        )
    }
}

object AppLanguageHelper {

    const val TAG_SYSTEM = "system"

    val supportedLanguages: List<SupportedLanguage> = listOf(
        SupportedLanguage(TAG_SYSTEM, "System Default", "Follow device language", false),
        SupportedLanguage("fa", "فارسی", "Persian", isRtl = true),
        SupportedLanguage("en", "English (US)", "English (United States)", isRtl = false),
        SupportedLanguage("en-GB", "English (UK)", "English (United Kingdom)", isRtl = false),
        SupportedLanguage("ar", "العربية", "Arabic", isRtl = true),
        SupportedLanguage("ar-SA", "العربية (السعودية)", "Arabic (Saudi Arabia)", isRtl = true),
        SupportedLanguage("ar-EG", "العربية (مصر)", "Arabic (Egypt)", isRtl = true),
        SupportedLanguage("ru", "Русский", "Russian", isRtl = false),
        SupportedLanguage("zh-CN", "中文 (简体)", "Chinese (Simplified)", isRtl = false),
        SupportedLanguage("zh-TW", "中文 (繁體)", "Chinese (Traditional)", isRtl = false),
        SupportedLanguage("zh-HK", "中文 (香港)", "Chinese (Hong Kong)", isRtl = false),
        SupportedLanguage("ko", "한국어", "Korean", isRtl = false),
        SupportedLanguage("ja", "日本語", "Japanese", isRtl = false),
        SupportedLanguage("tr", "Türkçe", "Turkish", isRtl = false),
        SupportedLanguage("fr", "Français", "French", isRtl = false),
        SupportedLanguage("fr-CA", "Français (Canada)", "French (Canada)", isRtl = false),
        SupportedLanguage("de", "Deutsch", "German", isRtl = false),
        SupportedLanguage("es", "Español", "Spanish", isRtl = false),
        SupportedLanguage("es-MX", "Español (México)", "Spanish (Mexico)", isRtl = false),
        SupportedLanguage("pt", "Português (Brasil)", "Portuguese (Brazil)", isRtl = false),
        SupportedLanguage("pt-PT", "Português (Portugal)", "Portuguese (Portugal)", isRtl = false),
        SupportedLanguage("it", "Italiano", "Italian", isRtl = false),
        SupportedLanguage("hi", "हिन्दी", "Hindi", isRtl = false),
        SupportedLanguage("ur", "اردو", "Urdu", isRtl = true),
        SupportedLanguage("id", "Bahasa Indonesia", "Indonesian", isRtl = false),
        SupportedLanguage("ms", "Bahasa Melayu", "Malay", isRtl = false),
        SupportedLanguage("uk", "Українська", "Ukrainian", isRtl = false),
        SupportedLanguage("nl", "Nederlands", "Dutch", isRtl = false),
        SupportedLanguage("pl", "Polski", "Polish", isRtl = false),
        SupportedLanguage("vi", "Tiếng Việt", "Vietnamese", isRtl = false),
        SupportedLanguage("th", "ไทย", "Thai", isRtl = false),
        SupportedLanguage("az", "Azərbaycan dili", "Azerbaijani", isRtl = false),
        SupportedLanguage("bn", "বাংলা", "Bengali", isRtl = false),
        SupportedLanguage("sv", "Svenska", "Swedish", isRtl = false),
        SupportedLanguage("el", "Ελληνικά", "Greek", isRtl = false),
        SupportedLanguage("ro", "Română", "Romanian", isRtl = false),
        SupportedLanguage("cs", "Čeština", "Czech", isRtl = false),
        SupportedLanguage("hu", "Magyar", "Hungarian", isRtl = false),
        SupportedLanguage("fi", "Suomi", "Finnish", isRtl = false),
        SupportedLanguage("da", "Dansk", "Danish", isRtl = false),
        SupportedLanguage("no", "Norsk", "Norwegian", isRtl = false),
        SupportedLanguage("ps", "پښتو", "Pashto", isRtl = true),
        SupportedLanguage("ku", "کوردی", "Kurdish (Sorani)", isRtl = true),
        SupportedLanguage("he", "עברית", "Hebrew", isRtl = true)
    )

    private const val LANG_PREFS = "shetab_lang_cache"
    private const val KEY_LANG = "lang_tag"

    @Volatile
    var currentLanguageTag: String = "fa"
        private set

    fun updateActiveLanguageTag(tag: String) {
        currentLanguageTag = tag.ifBlank { "fa" }
        runCatching {
            val locale = resolveLocale(currentLanguageTag)
            Locale.setDefault(locale)
        }
    }

    fun syncCachedLanguageTag(context: Context, tag: String) {
        val clean = tag.ifBlank { "fa" }
        updateActiveLanguageTag(clean)
        runCatching {
            context.applicationContext
                .getSharedPreferences(LANG_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LANG, clean)
                .apply()
        }
    }

    fun readCachedLanguageTag(context: Context): String {
        val cached = runCatching {
            context.getSharedPreferences(LANG_PREFS, Context.MODE_PRIVATE)
                .getString(KEY_LANG, null)
        }.getOrNull()
        val resolved = cached?.takeIf { it.isNotBlank() } ?: currentLanguageTag
        updateActiveLanguageTag(resolved)
        return resolved
    }

    fun resolveLocale(tag: String): Locale {
        if (tag == TAG_SYSTEM || tag.isBlank()) {
            val sysConfig = Resources.getSystem().configuration
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                sysConfig.locales[0] ?: Locale.getDefault()
            } else {
                @Suppress("DEPRECATION")
                sysConfig.locale ?: Locale.getDefault()
            }
        }
        return when (tag) {
            "zh-CN" -> Locale.SIMPLIFIED_CHINESE
            "zh-TW" -> Locale.TRADITIONAL_CHINESE
            "zh-HK" -> Locale.forLanguageTag("zh-Hant-TW")
            else -> Locale.forLanguageTag(tag)
        }
    }

    fun isRtl(tag: String): Boolean {
        if (tag == TAG_SYSTEM || tag.isBlank()) {
            return runCatching {
                val locale = resolveLocale(TAG_SYSTEM)
                TextUtils.getLayoutDirectionFromLocale(locale) == View.LAYOUT_DIRECTION_RTL
            }.getOrDefault(false)
        }
        val entry = supportedLanguages.firstOrNull { it.tag.equals(tag, ignoreCase = true) }
        if (entry != null) return entry.isRtl
        return runCatching {
            val locale = resolveLocale(tag)
            TextUtils.getLayoutDirectionFromLocale(locale) == View.LAYOUT_DIRECTION_RTL
        }.getOrDefault(false)
    }

    fun layoutDirectionFor(tag: String): LayoutDirection {
        return if (isRtl(tag)) LayoutDirection.Rtl else LayoutDirection.Ltr
    }

    fun createLocalizedContext(base: Context, tag: String = currentLanguageTag): Context {
        return runCatching {
            val locale = resolveLocale(tag)
            val config = Configuration(base.resources.configuration)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                config.setLocales(android.os.LocaleList(locale))
            } else {
                @Suppress("DEPRECATION")
                config.setLocale(locale)
            }
            config.setLayoutDirection(locale)
            val resContext = base.createConfigurationContext(config)
            // Keep ContextWrapper -> base chain intact so Activity/ActivityResultRegistryOwner stay resolvable!
            LocalizedContextWrapper(base, resContext)
        }.getOrDefault(base)
    }

    fun findLanguage(tag: String): SupportedLanguage {
        return supportedLanguages.firstOrNull { it.tag.equals(tag, ignoreCase = true) }
            ?: supportedLanguages[1]
    }
}
