package org.persiansms.app.feature.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.persiansms.app.R
import org.persiansms.app.design.AppIcon
import org.persiansms.app.design.BrandLockup
import org.persiansms.app.design.DetailRow
import org.persiansms.app.design.PageHeading
import org.persiansms.app.design.SignalArt
import org.persiansms.app.design.Space

@Composable
internal fun OnboardingScreen(
    smsRoleHeld: Boolean,
    smsRoleAvailable: Boolean,
    onRequestAccess: () -> Unit,
    onSkip: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val compact = maxHeight < 660.dp
        Column(
            Modifier.widthIn(max = Space.contentWidth).fillMaxWidth().fillMaxHeight()
                .padding(horizontal = Space.gutter),
        ) {
            Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())
                    .padding(vertical = Space.gutter),
                verticalArrangement = Arrangement.spacedBy(if (compact) Space.medium else Space.gutter),
            ) {
                BrandLockup()
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = colors.primaryContainer,
                    shape = MaterialTheme.shapes.extraLarge,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        SignalArt(R.drawable.ic_mark, featured = true, compact = compact)
                    }
                }
                PageHeading(
                    title = stringResource(R.string.onboarding_title),
                    description = stringResource(
                        R.string.onboarding_description,
                        stringResource(R.string.app_name),
                    ),
                )
                Column(verticalArrangement = Arrangement.spacedBy(Space.medium)) {
                    DetailRow(
                        icon = R.drawable.ic_device,
                        title = stringResource(R.string.offline_title),
                        description = stringResource(R.string.offline_description),
                    )
                    if (!smsRoleHeld) {
                        DetailRow(
                            icon = R.drawable.ic_lock,
                            title = stringResource(
                                if (smsRoleAvailable) R.string.onboarding_sms_title else R.string.onboarding_privacy_title,
                            ),
                            description = stringResource(
                                if (smsRoleAvailable) R.string.onboarding_sms_description else R.string.onboarding_privacy_description,
                            ),
                        )
                    }
                    DetailRow(
                        icon = R.drawable.ic_settings,
                        title = stringResource(R.string.sms_access_title),
                        description = stringResource(R.string.onboarding_access_description),
                    )
                }
            }
            Spacer(Modifier.height(Space.small))
            Button(
                onClick = onRequestAccess,
                modifier = Modifier.fillMaxWidth().heightIn(min = Space.touch),
                shapes = ButtonDefaults.shapes(
                    shape = MaterialTheme.shapes.medium,
                    pressedShape = MaterialTheme.shapes.small,
                ),
            ) {
                Text(stringResource(R.string.onboarding_request_access))
                Spacer(Modifier.width(Space.small))
                AppIcon(R.drawable.ic_arrow_forward)
            }
            TextButton(onClick = onSkip, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.onboarding_skip_access))
            }
            Spacer(Modifier.height(Space.gutter))
        }
    }
}
