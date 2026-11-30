package ua.rytm.app.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import ua.rytm.app.R
import ua.rytm.app.ui.theme.RytmDimens
import ua.rytm.app.ui.theme.RytmRadii
import ua.rytm.app.ui.theme.RytmSpacing

/** Occupies space in the scaffold so history rows stop above the collapse action. */
@Composable
internal fun HistoryCollapseBar(onCollapse: () -> Unit) {
    Box(
        Modifier.fillMaxWidth()
            .padding(horizontal = RytmDimens.ContentHorizontal)
            .padding(top = RytmSpacing.sm, bottom = RytmDimens.BottomContentClearance),
    ) {
        RytmOutlinedButton(
            onClick = onCollapse,
            modifier = Modifier.fillMaxWidth().heightIn(min = RytmDimens.TouchTarget),
            shape = RoundedCornerShape(RytmRadii.Row),
        ) {
            Text(stringResource(R.string.action_collapse_list))
        }
    }
}
