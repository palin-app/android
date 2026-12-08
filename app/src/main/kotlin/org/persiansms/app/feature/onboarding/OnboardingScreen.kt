package org.persiansms.app.feature.onboarding

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.launch
import org.persiansms.app.R
import org.persiansms.app.data.sms.ScanStatus
import org.persiansms.app.design.AppIcon
import org.persiansms.app.design.AppIconButton
import org.persiansms.app.design.AppMotion
import org.persiansms.app.design.AppPanel
import org.persiansms.app.design.AppPanelDivider
import org.persiansms.app.design.BrandLockup
import org.persiansms.app.design.DetailRow
import org.persiansms.app.design.LocalAppLocale
import org.persiansms.app.design.PageHeading
import org.persiansms.app.design.Space
import org.persiansms.app.design.primaryButtonColors
import org.persiansms.app.feature.sms.SmsAction
import org.persiansms.app.feature.sms.SmsPermission
import org.persiansms.app.feature.sms.SmsSetupTroubleshooting
import org.persiansms.app.feature.sms.SmsUiState
import org.persiansms.app.feature.sms.label
import org.persiansms.app.sms.HistoryScanProgress
import org.persiansms.app.sms.ONBOARDING_MIN_SCAN_PERCENT
import org.persiansms.app.sms.SmsAccess
import java.text.NumberFormat
import kotlin.math.abs

private enum class OnboardingStep { Spam, Privacy, Access, History }

@Composable
internal fun OnboardingScreen(
    state: SmsUiState,
    scan: HistoryScanProgress?,
    onSmsAction: (SmsAction) -> Unit,
    onFinish: () -> Unit,
) {
    val access = state.access
    val steps = OnboardingStep.entries
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val pager = rememberPagerState { steps.size }
    val scope = rememberCoroutineScope()
    val step = steps[pager.currentPage]
    val last = step == OnboardingStep.History
    var roleAttempted by rememberSaveable { mutableStateOf(false) }
    var messagesAttempted by rememberSaveable { mutableStateOf(false) }
    val requiredAction = requiredSetupAction(access)
    val setupAttempted = when (requiredAction) {
        SmsAction.RequestRole -> roleAttempted
        is SmsAction.RequestPermission -> messagesAttempted
        else -> false
    }
    val requestAccess = step == OnboardingStep.Access && requiredAction != null
    val canFinish = access.canFinishOnboarding(scan)

    fun turnTo(target: Int) {
        if (target in steps.indices && target != pager.currentPage && !pager.isScrollInProgress) {
            scope.launch {
                pager.animateScrollToPage(target, animationSpec = tween(AppMotion.pageMillis, easing = AppMotion.standard))
            }
        }
    }

    fun requestRequiredAccess() {
        val action = requiredAction ?: return
        when (action) {
            SmsAction.RequestRole -> roleAttempted = true
            is SmsAction.RequestPermission -> messagesAttempted = true
            else -> return
        }
        onSmsAction(action)
    }

    BackHandler(pager.currentPage > 0) { turnTo(pager.currentPage - 1) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 480.dp).fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = Space.compact),
                horizontalArrangement = Arrangement.spacedBy(Space.compact),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BrandLockup(Modifier.weight(1f), showVersion = true)
                OnboardingProgress(pager.currentPage, steps.size)
            }
            HorizontalPager(
                state = pager,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                reverseLayout = rtl,
                verticalAlignment = Alignment.Top,
            ) { page ->
                val pageStep = steps[page]
                val detailsPage = pageStep == OnboardingStep.Access || pageStep == OnboardingStep.History
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight)
                            .padding(horizontal = Space.gutter, vertical = Space.medium),
                        verticalArrangement = Arrangement.spacedBy(Space.medium, if (detailsPage) Alignment.Top else Alignment.CenterVertically),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        when (pageStep) {
                            OnboardingStep.Access -> PermissionsStep(access, requiredAction, setupAttempted, onSmsAction)
                            OnboardingStep.History -> {
                                OnboardingReadyPreview(access.canSend)
                                val locale = LocalAppLocale.current
                                val minimum = remember(locale) {
                                    NumberFormat.getPercentInstance(locale).format(ONBOARDING_MIN_SCAN_PERCENT / 100.0)
                                }
                                PageHeading(
                                    title = stringResource(R.string.onboarding_finish_title),
                                    description = when {
                                        access.canSend && canFinish -> stringResource(R.string.onboarding_scan_ready)
                                        access.canSend -> stringResource(R.string.onboarding_finish_description, minimum)
                                        canFinish -> stringResource(R.string.onboarding_sms_unavailable)
                                        else -> stringResource(R.string.onboarding_scan_access_required)
                                    },
                                )
                                if (access.canSend) {
                                    OnboardingHistoryScan(scan, state.spamScanUpdating, state.spamScanCommandFailed) {
                                        onSmsAction(SmsAction.ScanSpamHistory)
                                    }
                                } else if (requiredAction != null) {
                                    TextButton(
                                        onClick = { turnTo(OnboardingStep.Access.ordinal) },
                                        modifier = Modifier.heightIn(min = Space.touch),
                                    ) { Text(stringResource(R.string.onboarding_request_access)) }
                                }
                            }
                            OnboardingStep.Spam, OnboardingStep.Privacy -> {
                                val spam = pageStep == OnboardingStep.Spam
                                OnboardingPreview(
                                    spam = spam,
                                    active = pager.settledPage == page,
                                    modifier = Modifier.graphicsLayer {
                                        val offset = abs(pager.getOffsetDistanceInPages(page)).coerceAtMost(1f)
                                        val scale = 1f - 0.06f * offset
                                        scaleX = scale
                                        scaleY = scale
                                        alpha = 1f - 0.24f * offset
                                    },
                                )
                                PageHeading(
                                    title = stringResource(if (spam) R.string.onboarding_spam_title else R.string.onboarding_review_title),
                                    description = stringResource(if (spam) R.string.onboarding_spam_description else R.string.onboarding_review_description),
                                )
                            }
                        }
                    }
                }
            }
            Column(
                Modifier.fillMaxWidth().padding(horizontal = Space.gutter)
                    .padding(top = Space.small, bottom = Space.medium),
                verticalArrangement = Arrangement.spacedBy(Space.tiny),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Space.small),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val previous: @Composable () -> Unit = {
                        if (step != OnboardingStep.Spam) {
                            AppIconButton(
                                if (rtl) R.drawable.ic_arrow_forward else R.drawable.ic_back,
                                R.string.sms_back, { turnTo(pager.currentPage - 1) }, !pager.isScrollInProgress,
                            )
                        }
                    }
                    if (!rtl) previous()
                    Button(
                        onClick = {
                            when {
                                last -> onFinish()
                                requestAccess -> requestRequiredAccess()
                                else -> turnTo(pager.currentPage + 1)
                            }
                        },
                        enabled = !pager.isScrollInProgress && (!last || canFinish && !state.spamScanUpdating),
                        modifier = Modifier.weight(1f).heightIn(min = Space.touch),
                        colors = primaryButtonColors(),
                    ) {
                        if (!last && !requestAccess && rtl) {
                            Box(Modifier.padding(end = Space.small)) { AppIcon(R.drawable.ic_back) }
                        }
                        Text(
                            stringResource(when {
                                last -> R.string.onboarding_start
                                requestAccess && setupAttempted -> R.string.onboarding_retry_access
                                requestAccess && requiredAction == SmsAction.RequestRole -> R.string.sms_role_request
                                requestAccess -> R.string.sms_permissions_request
                                else -> R.string.onboarding_next
                            }),
                            modifier = Modifier.weight(1f, fill = false),
                            textAlign = TextAlign.Center,
                        )
                        if (!last && !requestAccess && !rtl) {
                            Box(Modifier.padding(start = Space.small)) { AppIcon(R.drawable.ic_arrow_forward) }
                        }
                    }
                    if (rtl) previous()
                }
            }
        }
    }
}

@Composable
private fun OnboardingHistoryScan(
    progress: HistoryScanProgress?,
    updating: Boolean,
    commandFailed: Boolean,
    onScan: () -> Unit,
) {
    val status = progress?.scan?.status
    val running = status == ScanStatus.RUNNING
    val complete = status == ScanStatus.COMPLETE
    val percent = if (complete) 100 else progress?.percent
    val colors = MaterialTheme.colorScheme
    AppPanel {
        Column(Modifier.padding(Space.medium), verticalArrangement = Arrangement.spacedBy(Space.compact)) {
            DetailRow(
                R.drawable.ic_search,
                stringResource(R.string.sms_scan_title),
                stringResource(R.string.onboarding_scan_background),
            )
            if (status != null) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Space.small),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(status.label()),
                        modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (status == ScanStatus.FAILED) colors.error else colors.onSurfaceVariant,
                    )
                    if (percent != null) {
                        val locale = LocalAppLocale.current
                        val label = remember(percent, locale) { NumberFormat.getPercentInstance(locale).format(percent / 100.0) }
                        Text(label, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            if (percent != null) {
                LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth())
            } else if (running) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            if (commandFailed) {
                Text(
                    stringResource(R.string.sms_scan_command_failed),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = colors.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (!running && !complete) {
                OutlinedButton(
                    onClick = onScan,
                    enabled = !updating,
                    modifier = Modifier.fillMaxWidth().heightIn(min = Space.touch),
                ) {
                    Text(stringResource(when {
                        updating -> R.string.onboarding_starting
                        status == ScanStatus.PAUSED || status == ScanStatus.FAILED -> R.string.sms_scan_resume
                        else -> R.string.onboarding_scan_action
                    }))
                }
            }
        }
    }
}

private fun requiredSetupAction(access: SmsAccess): SmsAction? = when {
    access.roleReady && access.available && !access.held -> SmsAction.RequestRole
    access.roleReady && access.held && access.missingSmsPermissions().isNotEmpty() -> SmsAction.RequestPermission(SmsPermission.Messages)
    else -> null
}

@Composable
private fun OnboardingProgress(page: Int, count: Int) {
    val colors = MaterialTheme.colorScheme
    val progress = stringResource(R.string.onboarding_progress, page + 1, count)
    val activeIndicator = if (LocalLayoutDirection.current == LayoutDirection.Rtl) count - 1 - page else page
    Row(
        Modifier.clearAndSetSemantics {
            contentDescription = progress
            liveRegion = LiveRegionMode.Polite
        },
        horizontalArrangement = Arrangement.spacedBy(Space.tiny),
    ) {
        repeat(count) { index ->
            val selected = index == activeIndicator
            val width by animateDpAsState(
                targetValue = if (selected) 24.dp else 8.dp,
                animationSpec = tween(AppMotion.layoutMillis, easing = AppMotion.standard),
                label = "onboarding progress",
            )
            Box(
                Modifier.width(width).height(8.dp)
                    .background(if (selected) colors.primary else colors.outlineVariant, CircleShape),
            )
        }
    }
}

@Composable
private fun PermissionsStep(
    access: SmsAccess,
    requiredAction: SmsAction?,
    attempted: Boolean,
    onAction: (SmsAction) -> Unit,
) {
    PageHeading(
        title = stringResource(R.string.onboarding_access_title),
        description = stringResource(when {
            access.canSend -> R.string.onboarding_access_ready
            requiredAction == null -> R.string.onboarding_sms_unavailable
            else -> R.string.onboarding_access_description
        }),
    )
    Text(
        stringResource(R.string.onboarding_required_title),
        modifier = Modifier.fillMaxWidth(),
        style = MaterialTheme.typography.titleMedium,
    )
    AppPanel {
        SetupPermissionRow(
            R.drawable.ic_chat_tab,
            R.string.onboarding_default_sms_title,
            when {
                !access.roleReady -> R.string.sms_role_pending
                !access.available && !access.held -> R.string.sms_role_unavailable
                access.held -> R.string.sms_role_active
                else -> R.string.onboarding_sms_description
            },
            granted = access.held,
        )
        AppPanelDivider()
        SetupPermissionRow(
            R.drawable.ic_lock,
            R.string.onboarding_sms_title,
            if (access.held) R.string.sms_permissions_description else R.string.onboarding_wait_for_role,
            granted = access.canSend,
        )
    }
    if (requiredAction != null && attempted) {
        key(requiredAction) { SmsSetupTroubleshooting(onAction, initiallyExpanded = true) }
    }
    if (access.canSend) {
        Text(
            stringResource(R.string.onboarding_optional_title),
            modifier = Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.titleMedium,
        )
        AppPanel {
            SetupPermissionRow(
                R.drawable.ic_people, R.string.tab_contacts, R.string.onboarding_contacts_description,
                access.contacts,
            ) { onAction(SmsAction.RequestPermission(SmsPermission.Contacts)) }
            if (access.available) {
                AppPanelDivider()
                SetupPermissionRow(
                    R.drawable.ic_sim_card, R.string.sms_sim_access_title, R.string.onboarding_sim_description,
                    access.sims,
                ) { onAction(SmsAction.RequestPermission(SmsPermission.Sim)) }
            }
            AppPanelDivider()
            SetupPermissionRow(
                R.drawable.ic_bell, R.string.sms_notifications_access_title, R.string.onboarding_notifications_description,
                access.notifications,
            ) { onAction(SmsAction.RequestPermission(SmsPermission.Notifications)) }
        }
    }
    Text(
        stringResource(R.string.onboarding_privacy_description),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun SetupPermissionRow(
    @DrawableRes icon: Int,
    @StringRes title: Int,
    @StringRes description: Int,
    granted: Boolean,
    onRequest: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Space.medium, vertical = Space.compact),
        horizontalArrangement = Arrangement.spacedBy(Space.compact),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            shape = MaterialTheme.shapes.small,
            color = if (granted) colors.tertiaryContainer else colors.secondaryContainer,
            contentColor = if (granted) colors.onTertiaryContainer else colors.onSecondaryContainer,
        ) {
            Box(Modifier.size(Space.extraLarge), contentAlignment = Alignment.Center) { AppIcon(icon) }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(description), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        if (granted) {
            Icon(
                painterResource(R.drawable.ic_check),
                stringResource(R.string.sms_permission_granted),
                modifier = Modifier.size(20.dp).semantics { liveRegion = LiveRegionMode.Polite },
                tint = colors.tertiary,
            )
        } else if (onRequest != null) {
            val label = stringResource(R.string.onboarding_allow_permission_named, stringResource(title))
            TextButton(
                onClick = onRequest,
                modifier = Modifier.heightIn(min = Space.touch).semantics { contentDescription = label },
            ) {
                Text(stringResource(R.string.onboarding_allow_permission))
            }
        }
    }
}
