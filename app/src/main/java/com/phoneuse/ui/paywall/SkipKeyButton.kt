package com.phoneuse.ui.paywall

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.phoneuse.app.HostedPlan
import com.phoneuse.i18n.tr
import com.phoneuse.plans.Plans
import com.phoneuse.stats.Why
import com.phoneuse.ui.theme.ButtonKind
import com.phoneuse.ui.theme.PuButton

/**
 * Beside every offer of the free key: the way for someone who would rather have nothing to set up. Not there while no
 * plans are on sale, nor for someone who has Pro or has just paid for Plus.
 */
@Composable
fun SkipKeyButton(modifier: Modifier = Modifier) {
    val sales by HostedPlan.sales.collectAsState()
    val usage by HostedPlan.usage.collectAsState()
    val bought by HostedPlan.bought.collectAsState()
    if (sales != true || usage?.plan == "pro" || bought?.holds == true) return
    PuButton(
        tr("Skip the key with Pro", "프로로 키 없이 쓰기"), { Plans.open(Why.NO_KEY) },
        modifier.fillMaxWidth(), kind = ButtonKind.OUTLINE, height = 52.dp, radius = 26.dp, fontSize = 16,
    )
}
