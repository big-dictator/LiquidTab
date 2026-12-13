package io.github.offlineglass.hook

import android.app.LocaleManager
import android.content.Context
import android.app.LocaleConfig
import android.content.res.AssetManager
import org.lsposed.hiddenapibypass.HiddenApiBypass
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.config.ManagerLanguage
import java.util.Locale
import android.os.LocaleList

/** Applies the module language from inside the target process and restores its prior app locale. */
internal object TargetAppLanguageSync {
    private const val PREFS = "liquidtab_target_language_sync_v1"
    private const val KEY_ORIGINAL = "original_app_locales"
    private const val KEY_LAST_APPLIED = "last_applied_app_locales"
    private const val ENGLISH_TAGS = "en-US"

    private val supportedTags = mutableMapOf<ManagerLanguage, String?>()

    private fun supportedTag(context: Context, language: ManagerLanguage): String? {
        val requested = Locale.forLanguageTag(language.value)
        val declared = runCatching { LocaleConfig(context).supportedLocales }.getOrNull()?.takeUnless { it.isEmpty }
        val locales = if (declared != null) {
            List(declared.size()) { declared[it] }
        } else {
            // AssetManager.locales also includes Android's translations, which
            // cannot establish that the application itself ships a language.
            val assets = context.assets
            val tags = runCatching {
                HiddenApiBypass.invoke(AssetManager::class.java, assets, "getNonSystemLocales") as? Array<*>
            }.getOrNull() ?: return null
            tags.filterIsInstance<String>().map { Locale.forLanguageTag(it.replace('_', '-')) }
        }
        val matches = locales.filter { it.language == requested.language }
        return (matches.find { it == requested } ?: matches.find { it.country.isEmpty() }
            ?: matches.firstOrNull())?.toLanguageTag()
    }

    @Synchronized
    fun apply(context: Context, packageName: String, config: GlassConfig, supportsEnglish: Boolean) {
        if (context.packageName != packageName) return
        if (packageName in setOf("com.android.systemui", "com.miui.home", "com.miui.securitycenter",
                "com.miui.personalassistant")) return
        val tag = when {
            !config.enabled -> null
            config.managerEnglishNavigationLabels && supportsEnglish -> ENGLISH_TAGS
            config.managerLanguage != ManagerLanguage.CHINESE -> {
                val language = config.managerLanguage
                if (!supportedTags.containsKey(language)) supportedTags[language] = supportedTag(context, language)
                supportedTags[language]
            }
            else -> null
        }
        val state = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val original = state.getString(KEY_ORIGINAL, null)
        if (tag == null && original == null) return
        val localeManager = context.getSystemService(LocaleManager::class.java) ?: return
        val current = localeManager.applicationLocales.toLanguageTags()
        val lastApplied = state.getString(KEY_LAST_APPLIED, ENGLISH_TAGS)
        if (tag == null) {
            if (current == lastApplied) {
                localeManager.applicationLocales = LocaleList.forLanguageTags(original.orEmpty())
            }
            state.edit().clear().commit()
            return
        }
        if (current == tag && original == null) return
        if (original == null || lastApplied != tag) {
            // Record the initial language before Android can recreate the activity.
            if (!state.edit().putString(KEY_ORIGINAL, original ?: current)
                    .putString(KEY_LAST_APPLIED, tag).commit()) return
        }
        if (current != tag) localeManager.applicationLocales = LocaleList.forLanguageTags(tag)
    }
}
