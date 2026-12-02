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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.persiansms.app.R
import org.persiansms.app.data.sms.SmsScan
import org.persiansms.app.design.AppIcon
import org.persiansms.app.design.AppIconButton
import org.persiansms.app.design.AppMotion
import org.persiansms.app.design.AppPanel
import org.persiansms.app.design.AppPanelDivider
import org.persiansms.app.design.BrandLockup
import org.persiansms.app.design.DetailRow
import org.persiansms.app.design.LocalAppDarkTheme
import org.persiansms.app.design.PageHeading
import org.persiansms.app.design.Space
import org.persiansms.app.design.primaryButtonColors
import org.persiansms.app.feature.sms.SmsAction
import org.persiansms.app.feature.sms.SmsUiState
import org.persiansms.app.feature.sms.SpamHistoryScanCard
import kotlin.math.abs

private enum class OnboardingStep { Spam, Review, Access, History }

@Composable
internal fun OnboardingScreen(
    state: SmsUiState,
    scan: SmsScan?,
    onSmsAction: (SmsAction) -> Unit,
    onRequestAccess: () -> Unit,
    onFinish: () -> Unit,
) {
    val access = state.access
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val steps = OnboardingStep.entries
    val pager = rememberPagerState { steps.size }
    val scope = rememberCoroutineScope()
    val step = steps[pager.currentPage]
    val last = step == OnboardingStep.History
    val canChooseRole = access.roleReady && access.available && !access.held
    val scanAvailable = access.read || canChooseRole || access.held
    val canFinish = scan != null || !scanAvailable
    val needsMessages = canChooseRole || access.held && !access.canSend
    val needsContacts = !access.contacts
    val needsSim = access.available && !access.sims
    val needsNotifications = !access.notifications
    val needsSetup = needsMessages || needsContacts || needsSim || needsNotifications
    val requestAccess = step == OnboardingStep.Access && needsSetup

    fun turnPage(offset: Int) {
        val target = pager.currentPage + offset
        if (target in steps.indices && !pager.isScrollInProgress) {
            scope.launch {
                pager.animateScrollToPage(target, animationSpec = tween(AppMotion.pageMillis, easing = AppMotion.standard))
            }
        }
    }

    BackHandler(pager.currentPage > 0) { turnPage(-1) }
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
                reverseLayout = rtl,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) { page ->
                val pageStep = steps[page]
                val detailsPage = pageStep == OnboardingStep.Access || pageStep == OnboardingStep.History
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight)
                            .padding(horizontal = Space.gutter, vertical = Space.medium),
                        verticalArrangement = Arrangement.spacedBy(Space.gutter, if (detailsPage) Alignment.Top else Alignment.CenterVertically),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (pageStep == OnboardingStep.Access) {
                            PermissionsStep(
                                canChooseRole = canChooseRole,
                                messagesUnavailable = !access.held && !canChooseRole,
                                needsMessages = needsMessages,
                                needsContacts = needsContacts,
                                needsSim = needsSim,
                                needsNotifications = needsNotifications,
                                needsSetup = needsSetup,
                            )
                        } else if (pageStep == OnboardingStep.History) {
                            PageHeading(title = stringResource(R.string.sms_scan_title), centered = false)
                            if (access.read) {
                                SpamHistoryScanCard(scan, state, onSmsAction, startLabel = R.string.onboarding_start_scan)
                            } else {
                                AppPanel {
                                    DetailRow(
                                        R.drawable.ic_lock,
                                        stringResource(R.string.onboarding_sms_title),
                                        stringResource(
                                            if (scanAvailable) R.string.onboarding_scan_access_required else R.string.onboarding_sms_unavailable,
                                        ),
                                        Modifier.padding(Space.medium),
                                    )
                                    if (scanAvailable) {
                                        TextButton(onClick = onRequestAccess, modifier = Modifier.padding(horizontal = Space.small)) {
                                            Text(stringResource(R.string.onboarding_request_access))
                                        }
                                    }
                                }
                            }
                        } else {
                            val spam = pageStep == OnboardingStep.Spam
                            OnboardingPreview(
                                spam,
                                Modifier.graphicsLayer {
                                    val offset = abs(pager.getOffsetDistanceInPages(page)).coerceAtMost(1f)
                                    val scale = 1f - 0.06f * offset
                                    scaleX = scale
                                    scaleY = scale
                                    alpha = 1f - 0.24f * offset
                                },
                            )
                            PageHeading(
                                title = stringResource(if (spam) R.string.onboarding_spam_title else R.string.onboarding_review_title),
                                description = stringResource(
                                    if (spam) R.string.onboarding_spam_description else R.string.onboarding_review_description,
                                ),
                            )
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
                                R.string.sms_back, { turnPage(-1) }, !pager.isScrollInProgress,
                            )
                        }
                    }
                    if (!rtl) previous()
                    Button(
                        onClick = {
                            when {
                                last -> onFinish()
                                requestAccess -> onRequestAccess()
                                else -> turnPage(1)
                            }
                        },
                        enabled = !pager.isScrollInProgress && (!last || canFinish),
                        modifier = Modifier.weight(1f).heightIn(min = Space.touch),
                        colors = primaryButtonColors(),
                    ) {
                        if (!last && !requestAccess && rtl) {
                            Box(Modifier.padding(end = Space.small)) { AppIcon(R.drawable.ic_back) }
                        }
                        Text(
                            stringResource(when {
                                last -> R.string.onboarding_continue
                                requestAccess -> R.string.onboarding_request_access
                                else -> R.string.onboarding_next
                            }),
                            textAlign = TextAlign.Center,
                        )
                        if (!last && !requestAccess && !rtl) {
                            Box(Modifier.padding(start = Space.small)) { AppIcon(R.drawable.ic_arrow_forward) }
                        }
                    }
                    if (rtl) previous()
                }
                if (!last && (step != OnboardingStep.Access || requestAccess)) {
                    TextButton(
                        onClick = {
                            if (step == OnboardingStep.Access) turnPage(1)
                            else turnPage(OnboardingStep.Access.ordinal - pager.currentPage)
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = Space.touch),
                    ) {
                        Text(
                            stringResource(if (step == OnboardingStep.Access) R.string.onboarding_next else R.string.onboarding_skip_intro),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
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
    canChooseRole: Boolean,
    messagesUnavailable: Boolean,
    needsMessages: Boolean,
    needsContacts: Boolean,
    needsSim: Boolean,
    needsNotifications: Boolean,
    needsSetup: Boolean,
) {
    PageHeading(
        title = stringResource(R.string.onboarding_access_title),
        centered = false,
        description = stringResource(
            when {
                messagesUnavailable -> R.string.onboarding_sms_unavailable
                needsSetup -> R.string.onboarding_access_description
                else -> R.string.onboarding_access_ready
            },
        ),
    )
    val permissions = buildList {
        if (needsMessages) {
            add(OnboardingDetail(
                icon = R.drawable.ic_mark,
                title = R.string.onboarding_sms_title,
                description = if (canChooseRole) R.string.onboarding_sms_description else R.string.onboarding_sms_held_description,
            ))
        }
        if (needsContacts) {
            add(OnboardingDetail(R.drawable.ic_people, R.string.tab_contacts, R.string.onboarding_contacts_description))
        }
        if (needsSim) {
            add(OnboardingDetail(R.drawable.ic_sim_card, R.string.sms_sim_access_title, R.string.onboarding_sim_description))
        }
        if (needsNotifications) {
            add(OnboardingDetail(R.drawable.ic_bell, R.string.notification_settings_title, R.string.onboarding_notifications_description))
        }
    }
    val privacy = OnboardingDetail(R.drawable.ic_lock, R.string.onboarding_privacy_title, R.string.onboarding_privacy_description)
    if (LocalAppDarkTheme.current) {
        if (permissions.isNotEmpty()) {
            AppPanel {
                permissions.forEachIndexed { index, permission ->
                    if (index > 0) AppPanelDivider()
                    OnboardingDetailRow(permission, Modifier.padding(Space.medium))
                }
            }
        }
        AppPanel { OnboardingDetailRow(privacy, Modifier.padding(Space.medium)) }
    } else {
        if (permissions.isNotEmpty()) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.compact)) {
                permissions.forEach { OnboardingDetailRow(it) }
            }
        }
        OnboardingDetailRow(privacy)
    }
}

private data class OnboardingDetail(
    @DrawableRes val icon: Int,
    @StringRes val title: Int,
    @StringRes val description: Int,
)

@Composable
private fun OnboardingDetailRow(detail: OnboardingDetail, modifier: Modifier = Modifier) {
    DetailRow(detail.icon, stringResource(detail.title), stringResource(detail.description), modifier)
}
