package ua.rytm.app.ui.screens.finance

import androidx.annotation.StringRes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.delay
import ua.rytm.app.R
import ua.rytm.app.ui.screens.LocalProfileOverlay
import java.time.LocalTime

/** «Добрий вечір, Максиме» over the balance label; the name is the profile's nickname. */
@Composable
internal fun HeroGreeting() {
    var hour by remember { mutableIntStateOf(LocalTime.now().hour) }
    // Re-checked each minute, so a screen left open past 18:00 turns to evening.
    LaunchedEffect(Unit) { while (true) { delay(60_000); hour = LocalTime.now().hour } }
    val part = stringResource(greetingRes(hour))
    val nickname = LocalProfileOverlay.current.appearance.nickname.trim()
    val ukrainian = LocalConfiguration.current.locales[0].language == "uk"
    val name = if (ukrainian) ukrainianVocative(nickname) else nickname
    Text(
        text = if (name.isEmpty()) part else stringResource(R.string.finance_greeting_named, part, name),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** Morning 5–11, day 12–17, evening 18–22, night 23–4. */
@StringRes
internal fun greetingRes(hour: Int): Int = when (hour) {
    in 5..11 -> R.string.finance_greeting_morning
    in 12..17 -> R.string.finance_greeting_day
    in 18..22 -> R.string.finance_greeting_evening
    else -> R.string.finance_greeting_night
}

/**
 * Ukrainian addresses people in the vocative («Добрий вечір, Максиме»). Only
 * endings whose vocative is regular are changed; anything else (a Latin
 * nickname, two words, Ігор, Олег, Даша) stays as typed, since a wrong form
 * reads worse than the nominative.
 */
internal fun ukrainianVocative(name: String): String {
    val n = name.trim()
    if (n.length < 3 || n.contains(' ') || !n.all { it in 'А'..'я' || it in "ІіЇїЄєҐґ'’-" }) return n
    val lower = n.lowercase()
    fun swap(drop: Int, add: String) = n.dropLast(drop) + add
    return when {
        lower.endsWith("ій") -> swap(1, "ю")          // Андрій → Андрію
        lower.endsWith("ія") -> swap(1, "є")          // Марія → Маріє
        lower.endsWith("а") && lower[lower.length - 2] !in "жчшщ" -> swap(1, "о") // Олена → Олено
        lower.endsWith("ло") || lower.endsWith("ро") -> swap(1, "е") // Павло → Павле, Петро → Петре
        lower.endsWith("др") || lower.last() in "нмсдвт" -> n + "е" // Олександр → Олександре, Максим → Максиме
        else -> n
    }
}
