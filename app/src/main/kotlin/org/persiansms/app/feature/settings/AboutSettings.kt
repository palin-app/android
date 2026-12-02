package org.persiansms.app.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import org.persiansms.app.R
import org.persiansms.app.design.AppPanel
import org.persiansms.app.design.AppPanelDivider
import org.persiansms.app.design.BrandLockup
import org.persiansms.app.design.Space

private const val ownerGitHubUrl = "https://github.com/mohamad-fallah"
private const val ownerGitHubHandle = "@mohamad-fallah"

@Composable
internal fun AboutSettings() {
    val colors = MaterialTheme.colorScheme
    val uriHandler = LocalUriHandler.current
    var linkFailed by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.gutter)) {
        AppPanel {
            Column(Modifier.fillMaxWidth().padding(Space.medium), verticalArrangement = Arrangement.spacedBy(Space.medium)) {
                BrandLockup(showVersion = true)
                Text(
                    stringResource(R.string.about_project_description),
                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                )
            }
        }
        SettingsSection(R.string.about_project_developer) {
            Column(Modifier.fillMaxWidth().padding(Space.medium), verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
                Text(stringResource(R.string.about_owner_name), style = MaterialTheme.typography.titleMedium)
            }
            AppPanelDivider()
            SettingsRow(R.string.about_owner_github, R.drawable.ic_language, ownerGitHubHandle) {
                linkFailed = try {
                    uriHandler.openUri(ownerGitHubUrl)
                    false
                } catch (_: IllegalArgumentException) {
                    true
                } catch (_: SecurityException) {
                    true
                }
            }
            if (linkFailed) {
                Text(
                    stringResource(R.string.about_github_error),
                    modifier = Modifier.padding(start = Space.medium, end = Space.medium, bottom = Space.medium),
                    style = MaterialTheme.typography.bodySmall, color = colors.error,
                )
            }
        }
    }
}
