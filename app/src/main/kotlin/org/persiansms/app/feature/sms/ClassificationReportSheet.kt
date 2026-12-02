package org.persiansms.app.feature.sms

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.persiansms.app.R
import org.persiansms.app.design.AppPanel
import org.persiansms.app.design.SheetHeader
import org.persiansms.app.design.SlidingSheet
import org.persiansms.app.design.Space
import org.persiansms.app.diagnostics.ClassificationFeedback
import org.persiansms.app.diagnostics.Diagnostics

@Composable
internal fun ClassificationReportSheet(report: ClassificationFeedback, onAction: (SmsAction) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var expectedSpam by remember { mutableStateOf(report.expectedSpam) }
    var excerpt by remember { mutableStateOf("") }
    var failed by remember { mutableStateOf(false) }
    var sharing by remember { mutableStateOf(false) }
    LaunchedEffect(report.excerpt) { excerpt = report.excerpt.orEmpty() }
    val edited = report.copy(expectedSpam = expectedSpam, excerpt = excerpt.takeIf { report.excerpt != null && it.isNotBlank() })
    val preview = remember(edited) { edited.toJson().toString(2) }
    SlidingSheet(onDismiss = { onAction(SmsAction.DismissClassificationReport) }, showDragHandle = true) { enabled, dismissThen ->
        SheetHeader(R.string.diagnostics_report_classification, onClose = { dismissThen {} }, enabled = enabled)
        Column(
            Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Space.medium),
            verticalArrangement = Arrangement.spacedBy(Space.small),
        ) {
            Text(stringResource(R.string.diagnostics_expected), style = MaterialTheme.typography.titleSmall)
            Column(Modifier.fillMaxWidth().selectableGroup()) {
                for (spam in listOf(true, false)) {
                    Row(
                        Modifier.fillMaxWidth().selectable(expectedSpam == spam, enabled = enabled && !sharing, role = Role.RadioButton) {
                            expectedSpam = spam
                        },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(expectedSpam == spam, onClick = null, modifier = Modifier.padding(Space.compact))
                        Text(stringResource(if (spam) R.string.tab_spam else R.string.sms_not_spam))
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().toggleable(report.excerpt != null, enabled = enabled && !sharing, role = Role.Checkbox) {
                    if (!it) excerpt = ""
                    onAction(SmsAction.IncludeClassificationExcerpt(it))
                }.padding(vertical = Space.small),
                horizontalArrangement = Arrangement.spacedBy(Space.small),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(report.excerpt != null, onCheckedChange = null)
                Text(stringResource(R.string.diagnostics_include_excerpt))
            }
            if (report.excerpt != null) {
                OutlinedTextField(
                    excerpt, { excerpt = it.take(800) }, Modifier.fillMaxWidth(), enabled = enabled && !sharing,
                    label = { Text(stringResource(R.string.diagnostics_edit_excerpt)) }, minLines = 2, maxLines = 4,
                )
                Text(stringResource(R.string.diagnostics_excerpt_note), style = MaterialTheme.typography.bodySmall)
            }
            Text(stringResource(R.string.diagnostics_report_preview), style = MaterialTheme.typography.titleSmall)
            AppPanel {
                SelectionContainer {
                    Text(preview, Modifier.fillMaxWidth().padding(Space.medium), style = MaterialTheme.typography.bodySmall)
                }
            }
            if (failed) Text(stringResource(R.string.diagnostics_action_failed), color = MaterialTheme.colorScheme.error)
        }
        TextButton(
            onClick = {
                failed = false
                sharing = true
                scope.launch {
                    try {
                        val intent = Diagnostics.get(context).shareClassification(edited)
                        context.startActivity(Intent.createChooser(intent, null))
                    } catch (error: Exception) {
                        if (error is CancellationException) throw error
                        failed = true
                    } finally {
                        sharing = false
                    }
                }
            },
            enabled = enabled && !sharing,
            modifier = Modifier.align(Alignment.End).padding(Space.medium),
        ) { Text(stringResource(R.string.diagnostics_share_report)) }
    }
}
