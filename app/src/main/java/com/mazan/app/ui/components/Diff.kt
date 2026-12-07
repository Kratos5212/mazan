package com.mazan.app.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.mazan.app.ui.formatMoney
import com.mazan.app.ui.ltr
import com.mazan.app.ui.theme.Positive
import com.mazan.app.ui.theme.PositiveDark
import kotlin.math.abs

/** Within this many shekels the payslip and the estimate count as the same. */
const val SAME_MONEY = 10.0

/** "+₪120" / "-₪40" for a payslip-minus-estimate difference. */
fun signedMoney(d: Double): String = if (abs(d) < 0.5) formatMoney(0.0) else (if (d > 0) "⁦+⁩" else "") + formatMoney(d)

/** Green when the payslip gives at least the estimate, red when it is clearly less, the plain "OK" color when about the same. */
@Composable
fun diffColor(d: Double): Color = when {
    abs(d) <= SAME_MONEY -> MaterialTheme.colorScheme.primary
    d > 0 -> if (MaterialTheme.colorScheme.background.luminance() < 0.5f) PositiveDark else Positive
    else -> MaterialTheme.colorScheme.error
}
