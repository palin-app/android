package org.persiansms.app.feature.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import org.persiansms.app.R
import org.persiansms.app.design.AppIcon
import org.persiansms.app.design.BrandLockup
import org.persiansms.app.design.DetailRow
import org.persiansms.app.design.PageHeading
import org.persiansms.app.design.SignalArt
import org.persiansms.app.design.Space

@Composable
internal fun OnboardingScreen(onContinue: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = Space.contentWidth)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight)
                .padding(horizontal = Space.gutter, vertical = Space.gutter),
        ) {
            BrandLockup()
            Spacer(Modifier.height(Space.gutter))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = colors.primaryContainer,
                shape = MaterialTheme.shapes.extraLarge,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    SignalArt(R.drawable.ic_mark, featured = true)
                }
            }
            Spacer(Modifier.height(Space.gutter))
            PageHeading(
                title = stringResource(R.string.onboarding_title),
                description = stringResource(
                    R.string.onboarding_description,
                    stringResource(R.string.app_name),
                ),
            )
            Spacer(Modifier.height(Space.gutter))
            Column(verticalArrangement = Arrangement.spacedBy(Space.medium)) {
                DetailRow(
                    icon = R.drawable.ic_device,
                    title = stringResource(R.string.offline_title),
                    description = stringResource(R.string.offline_description),
                )
                DetailRow(
                    icon = R.drawable.ic_lock,
                    title = stringResource(R.string.onboarding_privacy_title),
                    description = stringResource(R.string.onboarding_privacy_description),
                )
            }
            Spacer(Modifier.height(Space.gutter))
            Spacer(Modifier.weight(1f))
            Button(
                onClick = onContinue,
                modifier = Modifier.fillMaxWidth().heightIn(min = Space.touch),
                shapes = ButtonDefaults.shapes(
                    shape = MaterialTheme.shapes.medium,
                    pressedShape = MaterialTheme.shapes.small,
                ),
            ) {
                Text(stringResource(R.string.onboarding_continue))
                Spacer(Modifier.width(Space.small))
                AppIcon(R.drawable.ic_arrow_back)
            }
        }
    }
}
