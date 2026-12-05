package ua.rytm.app.ui.screens.onboarding

import ua.rytm.app.ui.theme.RytmSpacing
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.launch
import ua.rytm.app.R
import ua.rytm.app.ui.theme.RytmRadii

private data class OnboardingPage(val preview: @Composable () -> Unit, @StringRes val title: Int, @StringRes val body: Int)

/**
 * Three pages about the app, then one question (Rytm 3.0 step 7): «Ти працюєш
 * змінами?». [onAnswerShifts] gets the answer (true = shifts); without it an
 * answer just completes. «Пропустити» completes without one.
 */
@Composable
fun OnboardingScreen(onAnswerShifts: ((Boolean) -> Unit)? = null, onComplete: () -> Unit) {
    val pages = remember {
        listOf(
            OnboardingPage({ FinancePreview() }, R.string.onboarding_finance_title, R.string.onboarding_finance_body),
            OnboardingPage({ BankPreview() }, R.string.onboarding_bank_title, R.string.onboarding_bank_body),
            OnboardingPage({ PrivacyPreview() }, R.string.onboarding_security_title, R.string.onboarding_security_body),
            // Last: the answer is what finishes the onboarding.
            OnboardingPage({ ShiftsPreview() }, R.string.onboarding_shifts_question, R.string.onboarding_shifts_question_body),
        )
    }
    fun answer(worksShifts: Boolean) { onAnswerShifts?.invoke(worksShifts) ?: onComplete() }
    // rememberSaveable, not remember: a rotation used to bounce the user
    // back to page 1.
    val pagerState = rememberPagerState(pageCount = { pages.size })
    val scope = rememberCoroutineScope()
    val page = pagerState.currentPage
    BoxWithConstraints(Modifier.fillMaxSize().testTag("onboarding-screen")) {
    val compactHeight = maxHeight < 500.dp
    val showPreview = maxHeight >= 640.dp
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 24.dp, vertical = if (compactHeight) 8.dp else 24.dp),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            ua.rytm.app.ui.components.RytmTextButton(onClick = onComplete) { Text(stringResource(R.string.action_skip)) }
        }
        // A real HorizontalPager: the only way forward used to be the Next
        // button — no swipe, no way back.
        // weight + scroll: the buttons stay on screen whatever the page holds
        // (a 320x568 screen at 1.3x font pushed «Далі» off with the preview).
        HorizontalPager(state = pagerState, modifier = Modifier.fillMaxWidth().weight(1f)) { index ->
            val pageData = pages[index]
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                // The preview needs room; on a short screen the text alone carries the page.
                if (showPreview) pageData.preview()
                Spacer(Modifier.height(if (compactHeight) 8.dp else 28.dp))
                Text(stringResource(pageData.title), style = if (compactHeight) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black, textAlign = TextAlign.Center)
                Spacer(Modifier.height(if (compactHeight) 4.dp else 12.dp))
                Text(stringResource(pageData.body), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }
        }
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            // The dots were decorative Boxes: TalkBack could not tell you
            // which page you were on.
            val pageStatus = stringResource(R.string.onboarding_page_status, page + 1, pages.size)
            Row(
                horizontalArrangement = Arrangement.spacedBy(RytmSpacing.sm),
                modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = pageStatus },
            ) {
                pages.indices.forEach { index ->
                    Box(
                        Modifier.size(if (index == page) 24.dp else 8.dp, 8.dp).background(
                            if (index == page) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            CircleShape,
                        ),
                    )
                }
            }
            Spacer(Modifier.height(if (compactHeight) 8.dp else 20.dp))
            if (page == pages.lastIndex) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
                // The question's two answers replace «Назад» / «Далі»; a swipe still goes back.
                ua.rytm.app.ui.components.RytmOutlinedButton(
                    onClick = { answer(false) },
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                    shape = RoundedCornerShape(RytmRadii.Row),
                ) { Text(stringResource(R.string.onboarding_shifts_no)) }
                Button(
                    onClick = { answer(true) },
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                    shape = RoundedCornerShape(RytmRadii.Row),
                ) { Text(stringResource(R.string.onboarding_shifts_yes)) }
            } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
                if (page > 0) {
                    ua.rytm.app.ui.components.RytmOutlinedButton(
                        onClick = { scope.launch { pagerState.animateScrollToPage(page - 1) } },
                        modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                        shape = RoundedCornerShape(RytmRadii.Row),
                    ) { Text(stringResource(R.string.action_back)) }
                }
                Button(
                    onClick = { scope.launch { pagerState.animateScrollToPage(page + 1) } },
                    // heightIn: a fixed 52dp clipped the label at large fonts.
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                    shape = RoundedCornerShape(RytmRadii.Row),
                ) { Text(stringResource(R.string.action_next)) }
            }
        }
    }
    }
}
