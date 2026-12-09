package app.conduit.android.ui

import app.conduit.android.data.tr
import app.conduit.android.data.trf
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AttachMoney
import androidx.compose.material.icons.outlined.Compress
import androidx.compose.material.icons.outlined.DonutLarge
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.conduit.android.proto.ContextBreakdown
import app.conduit.android.proto.SessionUsage
import app.conduit.android.proto.SessionUsageReadout
import app.conduit.android.ui.theme.ConduitColors
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Currency
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/**
 * The composer's context ring (`ContextRingView`, ComposerBar.swift:3578) and
 * the Context sheet it opens (`ContextSheet`, AuxiliaryViews.swift:62-329),
 * with the Usage card (`SessionUsageSection`, SessionUsageViews.swift:15-127).
 * Plan 2 task 2.7 slice A.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ContextSheet(viewModel: ChatViewModel, onDismiss: () -> Unit) {
    val meter by viewModel.contextMeter.collectAsStateWithLifecycle()
    var breakdown by remember { mutableStateOf<ContextBreakdown?>(null) }
    var usage by remember { mutableStateOf<SessionUsageReadout?>(null) }

    // The breakdown and the chat's usage are read once when the sheet opens
    // (AuxiliaryViews.swift:116-117). The ring itself follows live ticks.
    LaunchedEffect(Unit) {
        breakdown = viewModel.loadContextBreakdown()
        usage = viewModel.loadSessionUsage()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = ConduitColors.Background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text(
                text = tr("Context"),
                color = ConduitColors.TextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.fillMaxWidth(),
            )

            val segments = remember(breakdown) { contextSegments(breakdown) }
            val capacity = if (meter.max > 0) meter.max else breakdown?.contextMax ?: 0
            ContextSection(
                percent = meter.percent.roundToInt(),
                used = meter.used,
                capacity = capacity,
                warmUntil = meter.promptCacheWarmUntil,
                segments = segments,
                fallbackFraction = (meter.percent / 100.0).coerceIn(0.0, 1.0),
            )

            CompressCard(
                enabled = viewModel.canCompress,
                onCompress = {
                    viewModel.compressNow()
                    onDismiss()
                },
            )

            UsageSection(usage)
        }
    }
}

/**
 * The ring beside the composer's action (`ContextRingView`,
 * ComposerBar.swift:3578): a quiet track, the used share in gold, and the
 * percent in its middle.
 */
@Composable
fun ContextRing(percent: Double, modifier: Modifier = Modifier) {
    val fraction = (percent / 100.0).coerceIn(0.0, 1.0)
    Box(
        modifier = modifier
            .size(32.dp)
            .semantics {
                contentDescription = trf("Context usage, %s percent", percent.roundToInt())
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(32.dp)) {
            val stroke = 3.dp.toPx()
            val radius = (size.minDimension - stroke) / 2f
            drawCircle(
                color = ConduitColors.overlay(0.2f),
                radius = radius,
                style = Stroke(width = stroke),
            )
            if (fraction > 0.0) {
                drawArc(
                    color = ConduitColors.Accent,
                    startAngle = -90f,
                    sweepAngle = (fraction * 360.0).toFloat(),
                    useCenter = false,
                    topLeft = Offset(stroke / 2f, stroke / 2f),
                    size = Size(size.width - stroke, size.height - stroke),
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
            }
        }
        Text(
            text = "${percent.roundToInt()}%",
            color = ConduitColors.TextPrimary,
            fontSize = 9.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

/** One category in the window bar, after iOS `ContextWindowBar.Segment`. */
internal data class ContextSegment(
    val id: String,
    val label: String,
    val tokens: Int,
    val color: Color,
)

/** The categories' colours: Hermes' own when unique and known, else the palette in turn. */
internal fun contextSegments(breakdown: ContextBreakdown?): List<ContextSegment> {
    val categories = breakdown?.categories ?: return emptyList()
    val named = categories.map { contextColor(it.color) }
    val useNamed = named.all { it != null } &&
        categories.map { it.color.lowercase() }.distinct().size == categories.size
    return categories.mapIndexed { index, category ->
        ContextSegment(
            id = category.id,
            label = category.label,
            tokens = category.tokens,
            color = (if (useNamed) named[index] else null)
                ?: contextPalette[index % contextPalette.size],
        )
    }
}

private val contextPalette = listOf(
    ConduitColors.Accent,
    ConduitColors.Aura,
    Color(0xFF5AC8FA),   // teal
    Color(0xFFFF6FA5),   // pink
    Color(0xFF5E9BFF),   // blue
    Color(0xFF61CD80),   // green
    Color(0xFFF5A63D),   // orange
    Color(0xFFBD87FA),   // purple
)

private fun contextColor(name: String): Color? = when (name.trim().lowercase()) {
    "blue" -> Color(0xFF5E9BFF)
    "green" -> Color(0xFF61CD80)
    "orange" -> Color(0xFFF5A63D)
    "red" -> Color(0xFFFF453A)
    "purple" -> Color(0xFFBD87FA)
    "pink" -> Color(0xFFFF6FA5)
    "cyan" -> Color(0xFF5AC8FA)
    "amber", "yellow" -> ConduitColors.Accent
    else -> null
}

@Composable
private fun ContextSection(
    percent: Int,
    used: Int,
    capacity: Int,
    warmUntil: Double?,
    segments: List<ContextSegment>,
    fallbackFraction: Double,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ConduitColors.overlay(0.05f), RoundedCornerShape(20.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SectionLabel(tr("Context"), Icons.Outlined.DonutLarge)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "$percent%",
                color = ConduitColors.TextPrimary,
                fontSize = 40.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                modifier = Modifier.padding(end = 14.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = tr("of the window is used"),
                    color = ConduitColors.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = if (capacity > 0) {
                        trf("%s of %s tokens", contextNumber(used), contextNumber(capacity))
                    } else {
                        trf("%s tokens", contextNumber(used))
                    },
                    color = ConduitColors.TextSecondary,
                    fontSize = 13.sp,
                )
                PromptCachePill(warmUntil)
            }
        }
        ContextWindowBar(
            segments = segments,
            capacity = capacity.toDouble(),
            fallbackFraction = fallbackFraction,
        )
        if (segments.isNotEmpty()) {
            ContextLegend(segments = segments, capacity = capacity, used = used)
        }
    }
}

/** The prompt cache's state under the window's numbers (`PromptCachePill`, AuxiliaryViews.swift:28). */
@Composable
private fun PromptCachePill(warmUntil: Double?) {
    if (warmUntil == null) return
    // Judged on this phone's clock, so it turns cold on time.
    val now by produceState(initialValue = System.currentTimeMillis() / 1000.0, warmUntil) {
        while (true) {
            value = System.currentTimeMillis() / 1000.0
            delay(15_000L)
        }
    }
    val live = now < warmUntil
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .background(
                if (live) ConduitColors.Accent.copy(alpha = 0.16f) else ConduitColors.overlay(0.06f),
                RoundedCornerShape(50),
            )
            .padding(horizontal = 9.dp, vertical = 4.dp),
    ) {
        Box(
            Modifier
                .size(6.dp)
                .background(if (live) ConduitColors.Accent else ConduitColors.TextSecondary, CircleShape),
        )
        Text(
            text = if (live) {
                trf("Prompt cache live · %s left (until %s)", promptCacheTimeLeft(warmUntil, now), promptCacheClock(warmUntil))
            } else {
                tr("Prompt cache cold")
            },
            color = if (live) ConduitColors.Accent else ConduitColors.TextSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/** "4 min", "1 hr, 5 min", "<1 min" in the last minute (iOS `PromptCacheState.timeLeft`). */
internal fun promptCacheTimeLeft(warmUntil: Double, nowSeconds: Double): String {
    val remaining = (warmUntil - nowSeconds).coerceIn(0.0, 365.0 * 86_400.0).toInt()
    if (remaining < 60) return "<1 min"
    val hours = remaining / 3600
    val minutes = (remaining % 3600) / 60
    return when {
        hours > 0 && minutes > 0 -> "$hours hr, $minutes min"
        hours > 0 -> "$hours hr"
        else -> trf("%s min", minutes)
    }
}

/** The clock time the cache goes cold (iOS `PromptCacheState.clock`). */
internal fun promptCacheClock(warmUntil: Double): String =
    DateFormat.getTimeInstance(DateFormat.SHORT, Locale.getDefault())
        .format(Date((warmUntil * 1000.0).toLong()))

/** The window as one bar on a quiet track (`ContextWindowBar`, AuxiliaryViews.swift:289). */
@Composable
private fun ContextWindowBar(segments: List<ContextSegment>, capacity: Double, fallbackFraction: Double) {
    val shown = segments.filter { it.tokens > 0 }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(10.dp)
            .background(ConduitColors.overlay(0.08f), RoundedCornerShape(50)),
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(10.dp)) {
            if (shown.isEmpty()) {
                drawRoundRect(
                    color = ConduitColors.Accent,
                    size = Size(size.width * fallbackFraction.toFloat().coerceIn(0f, 1f), size.height),
                    cornerRadius = CornerRadius(size.height / 2f),
                )
            } else {
                val total = maxOf(capacity, shown.sumOf { it.tokens }.toDouble(), 1.0)
                val gap = 2.dp.toPx()
                var x = 0f
                shown.forEach { segment ->
                    val width = maxOf(3.dp.toPx(), ((size.width - shown.size * gap) * segment.tokens / total).toFloat())
                    drawRoundRect(
                        color = segment.color,
                        topLeft = Offset(x, 0f),
                        size = Size(width, size.height),
                        cornerRadius = CornerRadius(size.height / 2f),
                    )
                    x += width + gap
                }
            }
        }
    }
}

/** The bar's legend in two columns, Free last (`ContextLegend`, AuxiliaryViews.swift:245). */
@Composable
private fun ContextLegend(segments: List<ContextSegment>, capacity: Int, used: Int) {
    val shown = segments.filter { it.tokens > 0 }
    val filled = maxOf(shown.sumOf { it.tokens }, used)
    val rows = shown.map { it to true } +
        (if (capacity - filled > 0) listOf(ContextSegment("free", tr("Free"), capacity - filled, Color.Transparent) to false) else emptyList())
    // Two columns when each can hold a name and its number on one line (iOS has
    // the room on a wide screen); one column on a phone, so a number never wraps.
    BoxWithConstraints {
        val columns = if ((maxWidth - 18.dp) / 2 >= 200.dp) 2 else 1
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            rows.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    row.forEach { (segment, filledDot) ->
                        LegendRow(segment, filledDot, Modifier.weight(1f))
                    }
                    if (row.size < columns) Spacer(Modifier.weight((columns - row.size).toFloat()))
                }
            }
        }
    }
}

@Composable
private fun LegendRow(segment: ContextSegment, filledDot: Boolean, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (filledDot) {
            Box(Modifier.size(9.dp).background(segment.color, CircleShape))
        } else {
            Box(
                Modifier
                    .size(9.dp)
                    .background(Color.Transparent, CircleShape)
                    .padding(0.dp),
            ) {
                Canvas(Modifier.size(9.dp)) {
                    drawCircle(
                        color = ConduitColors.TextSecondary,
                        radius = (size.minDimension - 1.5.dp.toPx()) / 2f,
                        style = Stroke(width = 1.5.dp.toPx()),
                    )
                }
            }
        }
        Text(
            text = tr(segment.label),
            color = ConduitColors.TextPrimary,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = contextNumber(segment.tokens),
            color = ConduitColors.TextPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** Compress Now and its footnote (`compressCard`, AuxiliaryViews.swift:129-153). */
@Composable
private fun CompressCard(enabled: Boolean, onCompress: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedButton(
            onClick = onCompress,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = ConduitColors.TextPrimary),
        ) {
            Icon(Icons.Outlined.Compress, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(tr("Compress Now"))
        }
        Text(
            text = tr("Summarizes older messages so the chat has room again. The chat and its memory stay."),
            color = ConduitColors.TextSecondary,
            fontSize = 13.sp,
        )
    }
}

/** The chat's tokens and cost (`SessionUsageSection`, SessionUsageViews.swift:15-127). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UsageSection(readout: SessionUsageReadout?) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ConduitColors.overlay(0.05f), RoundedCornerShape(20.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SectionLabel(tr("Usage"), Icons.Outlined.AttachMoney)
        when (val shown = readout) {
            null -> Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    color = ConduitColors.TextSecondary,
                    strokeWidth = 1.5.dp,
                )
                Text(tr("Loading…"), color = ConduitColors.TextSecondary, fontSize = 15.sp)
            }
            is SessionUsageReadout.Loaded -> UsageTiles(shown.usage)
            SessionUsageReadout.NothingYet ->
                UsageCaption(tr("Nothing has run in this chat yet."))
            SessionUsageReadout.NeedsPluginUpdate ->
                UsageCaption(tr("Update the Conduit plugin on this host to see this chat's tokens and cost."))
            is SessionUsageReadout.Unavailable -> UsageCaption(shown.reason)
            SessionUsageReadout.Failed ->
                UsageCaption(tr("Couldn't load this chat's usage."))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UsageTiles(usage: SessionUsage) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            UsageTile(tr("Input"), usageNumber(usage.input))
            UsageTile(tr("Output"), usageNumber(usage.output))
            if (usage.cacheRead > 0) UsageTile(tr("Cache reads"), usageNumber(usage.cacheRead))
            UsageTile(
                label = if (usage.costStatus == SessionUsage.CostStatus.Estimated) tr("Estimated cost") else tr("Cost"),
                value = usageCost(usage),
                tinted = true,
            )
            UsageTile(tr("API calls"), usageNumber(usage.apiCalls))
        }
        if (usage.compressions > 0 || usage.subagentRuns > 0) {
            UsageCaption(tr("Includes the chat's compressions and the agents it started."))
        }
    }
}

@Composable
private fun UsageTile(label: String, value: String, tinted: Boolean = false) {
    Column(
        modifier = Modifier
            .heightIn(min = 52.dp)
            .background(
                if (tinted) ConduitColors.Accent.copy(alpha = 0.12f) else ConduitColors.overlay(0.04f),
                RoundedCornerShape(12.dp),
            )
            .padding(horizontal = 11.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = tr(label),
            color = if (tinted) ConduitColors.Accent else ConduitColors.TextSecondary,
            fontSize = 12.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            color = if (tinted) ConduitColors.Accent else ConduitColors.TextPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun UsageCaption(text: String) {
    Text(text = text, color = ConduitColors.TextSecondary, fontSize = 13.sp)
}

@Composable
private fun SectionLabel(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, contentDescription = null, tint = ConduitColors.Accent, modifier = Modifier.size(12.dp))
        Text(
            text = tr(title),
            color = ConduitColors.TextSecondary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/** The Usage card's cost, as iOS words it (`SessionUsageSection.cost`). */
internal fun usageCost(usage: SessionUsage): String = when (usage.costStatus) {
    SessionUsage.CostStatus.Unknown -> tr("Not reported by this host")
    SessionUsage.CostStatus.Included -> tr("Included in your plan")
    SessionUsage.CostStatus.Partial ->
        usage.costUSD?.let { trf("At least %s", usageMoney(it)) } ?: tr("Not reported by this host")
    SessionUsage.CostStatus.Actual, SessionUsage.CostStatus.Estimated ->
        usage.costUSD?.let { usageMoney(it) } ?: tr("Not reported by this host")
}

/** Hermes keeps cost in USD; small sums keep more digits (iOS `SessionUsageSection.money`). */
internal fun usageMoney(value: Double): String {
    val format = NumberFormat.getCurrencyInstance(Locale.US)
    format.currency = Currency.getInstance("USD")
    format.minimumFractionDigits = 2
    format.maximumFractionDigits = if (value > 0 && value < 1) 4 else 2
    return format.format(value)
}

internal fun usageNumber(value: Int): String = NumberFormat.getIntegerInstance().format(value)

private fun contextNumber(value: Int): String = NumberFormat.getIntegerInstance().format(value)
