// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.feature.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.joyelliot.zivplayer.designsystem.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class BundledLicense(val title: String, val assetPath: String)

private val bundledLicenses = listOf(
    BundledLicense("Apache License 2.0", "licenses/Apache-2.0.txt"),
    BundledLicense("AndroidLiquidGlass Notice", "licenses/liquid-glass-NOTICE.txt"),
    BundledLicense("PageStack Notice", "licenses/page-stack-NOTICE.txt"),
)

@Composable
fun AboutScreen(
    versionName: String,
    engineSummary: String,
    onBack: () -> Unit,
    bottomPadding: Dp = 0.dp,
) {
    val context = LocalContext.current
    var selectedLicense by remember { mutableStateOf<BundledLicense?>(null) }

    ZivScreen(
        title = stringResource(R.string.settings_about),
        bottomPadding = bottomPadding,
        leading = {
            ZivLibraryIconButton(ZivPlaybackIcon.BACK, stringResource(R.string.settings_back), onBack)
        },
    ) {
        ZivSettingsGroup(title = stringResource(R.string.about_section_app)) {
            ZivKeyValueRow(label = stringResource(R.string.about_version), value = versionName)
            ZivSettingsDivider()
            ZivKeyValueRow(label = stringResource(R.string.about_engine), value = engineSummary)
            ZivSettingsDivider()
            ZivKeyValueRow(label = stringResource(R.string.about_license), value = "GPL-3.0-or-later")
        }

        ZivSettingsGroup(title = stringResource(R.string.about_section_licenses)) {
            bundledLicenses.forEachIndexed { index, notice ->
                if (index > 0) ZivSettingsDivider()
                ZivSettingsNavigationRow(
                    title = notice.title,
                    detail = notice.assetPath,
                    icon = ZivPlaybackIcon.INFO,
                    onClick = { selectedLicense = notice },
                )
            }
        }
    }

    selectedLicense?.let { notice ->
        val loadingText = stringResource(R.string.about_license_loading)
        val unavailableText = stringResource(R.string.about_license_unavailable)
        val content by produceState(initialValue = loadingText, key1 = notice.assetPath) {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    context.assets.open(notice.assetPath).bufferedReader().use { it.readText() }
                }.getOrDefault(unavailableText)
            }
        }
        ZivLibraryDialog(
            title = notice.title,
            onDismiss = { selectedLicense = null },
        ) {
            ZivText(
                text = content,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                secondary = true,
            )
        }
    }
}
