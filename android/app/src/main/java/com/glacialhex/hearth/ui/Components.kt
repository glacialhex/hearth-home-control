package com.glacialhex.hearth.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.glacialhex.hearth.R
import com.glacialhex.hearth.link.LinkKind
import com.glacialhex.hearth.link.LinkStatus
import com.glacialhex.hearth.model.HomeState
import com.glacialhex.hearth.model.Notice

@Composable
fun HearthIcon(
    @DrawableRes icon: Int,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
    size: Dp = 24.dp,
    description: String? = null,
) = Icon(painterResource(icon), description, modifier.size(size), tint)

/**
 * The rounded tile everything on the Home screen sits in.
 *
 * @param tint fills the card with this colour instead of the plain surface.
 */
@Composable
fun HearthCard(
    modifier: Modifier = Modifier,
    tint: Color? = null,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    padding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = MaterialTheme.shapes.large
    val fill =
        if (tint == null) Modifier.background(MaterialTheme.colorScheme.surfaceContainerLow)
        else Modifier.background(Brush.verticalGradient(listOf(lerp(tint, Color.White, 0.18f), tint)))
    CompositionLocalProvider(LocalContentColor provides contentColor) {
        Column(modifier.fillMaxWidth().clip(shape).then(fill).padding(padding), content = content)
    }
}

/** A small coloured circle with an icon, used at the top of cards and in rows. */
@Composable
fun IconBadge(
    @DrawableRes icon: Int,
    color: Color,
    modifier: Modifier = Modifier,
    filled: Boolean = true,
    size: Dp = 36.dp,
) {
    val fill =
        if (filled) Modifier.background(Brush.verticalGradient(listOf(lerp(color, Color.White, 0.18f), color)))
        else Modifier.background(color.copy(alpha = 0.16f))
    Box(modifier.size(size).clip(CircleShape).then(fill), contentAlignment = Alignment.Center) {
        HearthIcon(icon, tint = if (filled) Color.White else color, size = size * 0.58f)
    }
}

/** Card heading: icon and title on the left, optional content on the right. */
@Composable
fun CardHeader(
    title: String,
    @DrawableRes icon: Int,
    color: Color,
    modifier: Modifier = Modifier,
    trailing: @Composable () -> Unit = {},
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconBadge(icon, color, filled = false, size = 32.dp)
        Spacer(Modifier.width(10.dp))
        Text(
            title,
            Modifier.weight(1f),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        trailing()
    }
}

/** Which board the app is on, and how that's going. */
@Composable
fun ConnectionPill(state: HomeState, modifier: Modifier = Modifier) {
    val hearth = MaterialTheme.hearth
    val dot = when (state.status) {
        is LinkStatus.Connected -> if (state.linkKind == LinkKind.DEMO) hearth.demo else hearth.good
        is LinkStatus.Connecting -> hearth.ember
        LinkStatus.BluetoothOff, LinkStatus.Unauthorized, LinkStatus.Unsupported -> hearth.alarm
        LinkStatus.Disconnected -> MaterialTheme.colorScheme.outline
    }
    Surface(modifier, shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(8.dp).background(dot, CircleShape))
            Text(statusText(state.status), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (state.signal != null) SignalBars(state.signal)
        }
    }
}

fun statusText(status: LinkStatus): String = when (status) {
    is LinkStatus.Connected -> status.name
    is LinkStatus.Connecting -> "Connecting to ${status.name}…"
    LinkStatus.BluetoothOff -> "Bluetooth is off"
    LinkStatus.Unauthorized -> "Bluetooth not allowed"
    LinkStatus.Unsupported -> "No Bluetooth"
    LinkStatus.Disconnected -> "Not connected"
}

@Composable
fun SignalBars(dbm: Int, modifier: Modifier = Modifier) {
    val level = when {
        dbm >= -60 -> 4
        dbm >= -70 -> 3
        dbm >= -80 -> 2
        else -> 1
    }
    Row(
        modifier.clearAndSetSemantics { contentDescription = "Signal $dbm dBm" },
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        for (bar in 1..4) {
            val color = LocalContentColor.current.copy(alpha = if (bar <= level) 1f else 0.25f)
            Box(Modifier.width(3.dp).height((3 + bar * 2).dp).background(color, RoundedCornerShape(1.dp)))
        }
    }
}

/** A short message that drops in at the top of the screen. */
@Composable
fun NoticeBanner(notice: Notice, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val (icon, color) = when (notice.kind) {
        Notice.Kind.INFO -> R.drawable.ic_info_filled to MaterialTheme.hearth.demo
        Notice.Kind.WARNING -> R.drawable.ic_warning_filled to MaterialTheme.hearth.ember
        Notice.Kind.ERROR -> R.drawable.ic_error_filled to MaterialTheme.hearth.alarm
    }
    Surface(
        modifier.widthIn(max = 520.dp).semantics { liveRegion = LiveRegionMode.Polite },
        shape = RoundedCornerShape(26.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        shadowElevation = 6.dp,
    ) {
        Row(
            Modifier.clickable(onClickLabel = "Dismiss", onClick = onDismiss).padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HearthIcon(icon, tint = color, size = 22.dp)
            Text(notice.text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** A heading with an explanation, for screens that have nothing to show. */
@Composable
fun EmptyState(@DrawableRes icon: Int, title: String, text: String, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        HearthIcon(icon, tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 44.dp)
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/** A titled group of rows in one card, with an optional explanation under it. */
@Composable
fun SectionCard(
    title: String?,
    modifier: Modifier = Modifier,
    footer: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth()) {
        if (title != null) SectionTitle(title)
        HearthCard(padding = PaddingValues(vertical = 6.dp), content = content)
        if (footer != null) {
            Text(
                footer,
                Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.padding(start = 16.dp, bottom = 8.dp).semantics { heading() },
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** One line of a [SectionCard]. */
@Composable
fun SettingRow(
    title: String,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    color: Color = Color.Unspecified,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    trailing: @Composable () -> Unit = {},
) {
    val base = MaterialTheme.colorScheme.onSurface
    val shown = (if (color == Color.Unspecified) base else color).copy(alpha = if (enabled) 1f else 0.4f)
    Row(
        modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) HearthIcon(icon, tint = shown, size = 22.dp)
        Text(title, Modifier.weight(1f), color = shown, style = MaterialTheme.typography.bodyLarge)
        trailing()
    }
}

@Composable
fun RowValue(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) =
    Text(text, color = color, style = MaterialTheme.typography.bodyLarge.tabular)

/** Centres a screen's content and keeps it readable on tablets and in landscape. */
@Composable
fun ReadableWidth(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.widthIn(max = 640.dp).fillMaxSize(), content = content)
    }
}
