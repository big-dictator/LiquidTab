package io.github.offlineglass.ui

import androidx.compose.runtime.Composable
import androidx.compose.material.icons.filled.Language
import io.github.offlineglass.config.ManagerLanguage
import io.github.offlineglass.config.ManagerSettings

@Composable
internal fun ManagerLanguageMenu(
    settings: ManagerSettings,
    actions: UiActions,
    content: @Composable (openMenu: () -> Unit) -> Unit,
) {
    val languages = ManagerLanguage.entries
    ManagerAnchoredPopup(
        settings = settings,
        items = languages.map(ManagerLanguage::menuLabel),
        selectedIndex = languages.indexOf(settings.language),
        choiceTitle = "语言/Language",
        leading = { ManagerHomeLeadingIcon(androidx.compose.material.icons.Icons.Default.Language) },
        onSelect = { index ->
            val language = languages[index]
            if (language != settings.language) actions.setLanguage(language)
        },
        content = content,
    )
}
