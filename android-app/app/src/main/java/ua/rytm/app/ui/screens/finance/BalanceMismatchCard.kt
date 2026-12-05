package ua.rytm.app.ui.screens.finance

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ua.rytm.app.R
import ua.rytm.app.bank.BalanceMismatch
import ua.rytm.app.ui.icons.AccountBalance
import ua.rytm.app.ui.icons.RytmIcons
import ua.rytm.app.ui.theme.RytmDimens
import ua.rytm.app.ui.theme.RytmRadii
import ua.rytm.app.ui.theme.RytmSpacing
import kotlin.math.abs

/**
 * «Баланс не збігається з банком»: the bank's push said one balance, Rytm
 * shows another. A gap within a few percent of the push's own payment is
 * offered as that payment's real amount (a foreign purchase pushed at an
 * estimate); anything else as one operation of the difference.
 */
@Composable
fun BalanceMismatchCard(
    mismatches: List<BalanceMismatch>,
    walletName: (String) -> String,
    walletCurrency: (String) -> String,
    onFix: (BalanceMismatch) -> Unit,
    onAddDifference: (BalanceMismatch, String) -> Unit,
    onDismiss: (BalanceMismatch) -> Unit,
) {
    val adjustComment = stringResource(R.string.bank_mismatch_comment)
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(RytmRadii.Card),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
    ) {
        Column(Modifier.padding(RytmSpacing.lg), verticalArrangement = Arrangement.spacedBy(RytmSpacing.md)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(RytmIcons.AccountBalance, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(RytmSpacing.sm))
                Text(stringResource(R.string.bank_mismatch_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            }
            mismatches.take(2).forEach { m ->
                val symbol = currencySymbol(walletCurrency(m.walletId))
                val hide = ua.rytm.app.ui.LocalHideAmounts.current
                fun money(v: Double) = if (hide) "••••" else "${formatMoney(v)} $symbol"
                Column(verticalArrangement = Arrangement.spacedBy(RytmSpacing.xs)) {
                    Text(
                        stringResource(R.string.bank_mismatch_line, walletName(m.walletId), money(m.bank), money(m.rytm)),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    val fixed = m.fixedAmount
                    Text(
                        when {
                            fixed == null -> stringResource(R.string.bank_mismatch_other, money(abs(m.diff)))
                            m.anchor?.type == TxType.INCOME -> stringResource(R.string.bank_mismatch_rate_income, money(fixed), money(m.anchor?.amount ?: 0.0))
                            else -> stringResource(R.string.bank_mismatch_rate_expense, money(fixed), money(m.anchor?.amount ?: 0.0))
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(RytmSpacing.sm, Alignment.End)) {
                        ua.rytm.app.ui.components.RytmTextButton(onClick = { onDismiss(m) }, modifier = Modifier.heightIn(min = RytmDimens.TouchTarget)) {
                            Text(stringResource(R.string.bank_mismatch_later))
                        }
                        Button(
                            onClick = { if (fixed != null) onFix(m) else onAddDifference(m, adjustComment) },
                            shape = RoundedCornerShape(RytmRadii.Control),
                            modifier = Modifier.heightIn(min = RytmDimens.TouchTarget),
                        ) {
                            Text(stringResource(if (fixed != null) R.string.bank_mismatch_fix else R.string.bank_mismatch_add))
                        }
                    }
                }
            }
        }
    }
}
