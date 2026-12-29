package org.lineageos.pcdiagnostics.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.round
import org.lineageos.pcui.scroll.desktopVerticalScroll
import org.lineageos.pcui.scroll.mouseDragScroll
import org.lineageos.pcui.scroll.rememberScrollbarAdapter
import org.lineageos.pcui.scroll.scrollbar

// The look shared by the PC apps (Files, Network manager, Task Manager, Diagnostics): a sidebar on the
// window's container color, pages of big rounded cards with generous padding, tonal accents.

val CARD_SHAPE = RoundedCornerShape(24.dp)
val TILE_SHAPE = RoundedCornerShape(16.dp)
val ROW_SHAPE = RoundedCornerShape(16.dp)
val PILL_SHAPE = RoundedCornerShape(percent = 50)
val GAP = 16.dp
/** The space between the icon, the texts and the values of a list row. */
val ROW_SPACING = 14.dp
val CARD_PADDING = 24.dp
val PAGE_MAX_WIDTH = 1280.dp
val PAGE_PADDING = PaddingValues(start = 28.dp, top = 20.dp, end = 28.dp, bottom = 28.dp)
private val COMPACT_WINDOW = 760.dp
private val SIDEBAR_WIDTH = 264.dp
private val RAIL_WIDTH = 96.dp

/** Digits of equal width, so numbers that change in place do not jitter. */
fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = "tnum")

/** The tonal role a metric, an icon or a state is drawn with. */
enum class Accent { PRIMARY, SECONDARY, TERTIARY, ERROR, NEUTRAL }

/** A tonal container, the color drawn on it, and the strong color for lines and bars. */
data class AccentColors(val container: Color, val onContainer: Color, val strong: Color)

private val ACCENT_COLORS: Map<Accent, (ColorScheme) -> AccentColors> = mapOf(
    Accent.PRIMARY to { AccentColors(it.primaryContainer, it.onPrimaryContainer, it.primary) },
    Accent.SECONDARY to { AccentColors(it.secondaryContainer, it.onSecondaryContainer, it.secondary) },
    Accent.TERTIARY to { AccentColors(it.tertiaryContainer, it.onTertiaryContainer, it.tertiary) },
    Accent.ERROR to { AccentColors(it.errorContainer, it.onErrorContainer, it.error) },
    Accent.NEUTRAL to { AccentColors(it.surfaceContainerHighest, it.onSurfaceVariant, it.outline) },
)

@Composable
fun Accent.colors(): AccentColors = ACCENT_COLORS.getValue(this)(MaterialTheme.colorScheme)

/** An icon on a tonal rounded square, as pages, cards and stats show their kind. */
@Composable
fun IconTile(icon: ImageVector, accent: Accent = Accent.PRIMARY, size: Dp = 48.dp, shape: Shape = TILE_SHAPE) {
    val colors = accent.colors()
    Box(Modifier.size(size).clip(shape).background(colors.container), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = colors.onContainer, modifier = Modifier.size(size * 0.5f))
    }
}

/**
 * The window: the sidebar (a rail when the window is narrow) and the page beside it. The background fills the whole
 * window; the sidebar and the page stay clear of the system bars (the top status bar of the two-bar layout covers a
 * maximized or fullscreen window) and of a caption bar the shell did not take out already.
 */
@Composable
fun AppWindow(
    modifier: Modifier = Modifier,
    sidebar: @Composable (isCompact: Boolean) -> Unit,
    content: @Composable () -> Unit,
) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainer) {
        BoxWithConstraints(modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            val isCompact = maxWidth < COMPACT_WINDOW
            Row(Modifier.fillMaxSize()) {
                sidebar(isCompact)
                Box(Modifier.weight(1f).fillMaxHeight()) { content() }
            }
        }
    }
}

/** The app's name and icon on top, then the navigation items. */
@Composable
fun Sidebar(title: String, icon: ImageVector, isCompact: Boolean, content: @Composable ColumnScope.() -> Unit) {
    val sidebarWidth = RAIL_WIDTH.takeIf { isCompact } ?: SIDEBAR_WIDTH
    Column(
        Modifier.width(sidebarWidth).fillMaxHeight().desktopVerticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally.takeIf { isCompact } ?: Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            Modifier.padding(start = 8.dp.takeUnless { isCompact } ?: 0.dp, bottom = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            IconTile(icon, Accent.PRIMARY, size = 40.dp, shape = RoundedCornerShape(12.dp))
            if (!isCompact) {
                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        content()
    }
}

/** A page of the sidebar: a pill with the icon (filled while selected) and the label; icon over label on a rail. */
@Composable
fun NavItem(label: String, icon: ImageVector, selectedIcon: ImageVector, isSelected: Boolean, isCompact: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val isHovered by interaction.collectIsHoveredAsState()
    val colors = MaterialTheme.colorScheme
    val target = listOf(isSelected to colors.secondaryContainer, isHovered to colors.surfaceContainerHighest)
        .firstOrNull { it.first }?.second ?: Color.Transparent
    val background by animateColorAsState(target, label = "nav")
    val content = colors.onSecondaryContainer.takeIf { isSelected } ?: colors.onSurfaceVariant
    val shown = selectedIcon.takeIf { isSelected } ?: icon
    if (isCompact) {
        Column(
            Modifier.fillMaxWidth().clip(ROW_SHAPE).hoverable(interaction)
                .clickable(interactionSource = interaction, indication = ripple(), onClick = onClick).padding(vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.size(width = 56.dp, height = 32.dp).clip(PILL_SHAPE).background(background), contentAlignment = Alignment.Center) {
                Icon(shown, contentDescription = null, tint = content, modifier = Modifier.size(22.dp))
            }
            Text(label, style = MaterialTheme.typography.labelMedium, color = content, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
        }
        return
    }
    Row(
        Modifier.fillMaxWidth().height(48.dp).clip(PILL_SHAPE).background(background).hoverable(interaction)
            .clickable(interactionSource = interaction, indication = ripple(), onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(shown, contentDescription = null, tint = content, modifier = Modifier.size(22.dp))
        Text(
            label,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold.takeIf { isSelected } ?: FontWeight.Medium,
            color = content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** A page that scrolls as a whole: centered, at most [PAGE_MAX_WIDTH] wide, its blocks [GAP] apart. */
@Composable
fun ScrollingPage(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Box(modifier.fillMaxSize().desktopVerticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = PAGE_MAX_WIDTH).fillMaxWidth().padding(PAGE_PADDING),
            verticalArrangement = Arrangement.spacedBy(GAP),
            content = content,
        )
    }
}

/** A page with long lists: the same frame as [ScrollingPage], built lazily. Space blocks with [gap]. */
@Composable
fun LazyPage(modifier: Modifier = Modifier, state: LazyListState = rememberLazyListState(), content: LazyListScope.() -> Unit) {
    Box(modifier.fillMaxSize().scrollbar(rememberScrollbarAdapter(state)), contentAlignment = Alignment.TopCenter) {
        LazyColumn(Modifier.widthIn(max = PAGE_MAX_WIDTH).fillMaxSize().mouseDragScroll(state), state = state, contentPadding = PAGE_PADDING, content = content)
    }
}

/** The space between two blocks of a [LazyPage]. */
fun LazyListScope.gap() = item(contentType = "gap") { Spacer(Modifier.height(GAP)) }

/** The page's title block: what is on the left (an icon tile, a back button), the title and subtitle, the actions. */
@Composable
fun PageHeader(
    title: String,
    subtitle: String?,
    modifier: Modifier = Modifier,
    leading: @Composable RowScope.() -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier.fillMaxWidth().padding(bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        leading()
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            subtitle?.let {
                Text(it, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, content = actions)
    }
}

/** A card's title row: its icon tile, title, optional subtitle and actions on the right. */
@Composable
fun CardHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    accent: Accent = Accent.PRIMARY,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        icon?.let { IconTile(it, accent, size = 40.dp, shape = RoundedCornerShape(12.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, content = actions)
    }
}

/**
 * A big rounded card on the window's container color. [inset] is the padding around the content; lists use a
 * small one so their rows' hover pills reach near the edge, and the title keeps the card's padding anyway.
 * A card that grows (a report that opens) passes Modifier.animateContentSize(); the others do not, so they can
 * sit in rows of equal height.
 */
@Composable
fun ContentCard(
    modifier: Modifier = Modifier,
    title: String? = null,
    subtitle: String? = null,
    icon: ImageVector? = null,
    accent: Accent = Accent.PRIMARY,
    inset: Dp = CARD_PADDING,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val headerInset = CARD_PADDING - inset
    Surface(modifier.fillMaxWidth(), shape = CARD_SHAPE, color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(inset)) {
            title?.let {
                CardHeader(
                    it,
                    Modifier.padding(start = headerInset, top = headerInset, end = headerInset, bottom = 16.dp),
                    subtitle,
                    icon,
                    accent,
                    actions,
                )
            }
            content()
        }
    }
}

/** Where a piece of a card split over several list items sits, for its corners. */
fun buildSegmentShape(isFirst: Boolean, isLast: Boolean): Shape {
    val top = 24.dp.takeIf { isFirst } ?: 0.dp
    val bottom = 24.dp.takeIf { isLast } ?: 0.dp
    return RectangleShape.takeIf { !isFirst && !isLast } ?: RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

/** One piece of a card that a lazy list draws item by item (a table's title, header, rows). */
@Composable
fun CardSegment(isFirst: Boolean, isLast: Boolean, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(buildSegmentShape(isFirst, isLast)).background(MaterialTheme.colorScheme.surface)
            .padding(start = 8.dp, end = 8.dp, top = 8.dp.takeIf { isFirst } ?: 0.dp, bottom = 8.dp.takeIf { isLast } ?: 0.dp),
        content = content,
    )
}

/** A summary number: its icon tile and label, the big value, an optional caption and footer (a bar, a sparkline). */
@Composable
fun StatCard(
    label: String,
    value: String,
    icon: ImageVector,
    accent: Accent,
    modifier: Modifier = Modifier,
    caption: String? = null,
    footer: (@Composable () -> Unit)? = null,
) {
    Surface(modifier, shape = CARD_SHAPE, color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IconTile(icon, accent, size = 36.dp, shape = RoundedCornerShape(10.dp))
                Text(label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Column {
                Text(value, style = MaterialTheme.typography.headlineMedium.tabular(), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                caption?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            footer?.invoke()
        }
    }
}

/** The summary row on top of a data page: stat cards side by side, wrapping to two or one column when narrow. */
@Composable
fun StatGrid(cards: List<@Composable (Modifier) -> Unit>, modifier: Modifier = Modifier, minCardWidth: Dp = 210.dp) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val columns = chooseColumns(cards.size, (maxWidth / minCardWidth).toInt())
        Column(verticalArrangement = Arrangement.spacedBy(GAP)) {
            cards.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(GAP)) {
                    row.forEach { card -> card(Modifier.weight(1f).fillMaxHeight()) }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** As many columns as fit, preferring a count that splits the cards evenly (4 cards: 4, 2 or 1 per row). */
private fun chooseColumns(count: Int, fit: Int): Int {
    val most = fit.coerceIn(1, count.coerceAtLeast(1))
    return (most downTo 2).firstOrNull { count % it == 0 } ?: most
}

/** Cards in columns ([maxColumns] at most, each at least [minColumnWidth]); card i goes to column i mod n. */
@Composable
fun CardColumns(cards: List<@Composable () -> Unit>, minColumnWidth: Dp = 440.dp, maxColumns: Int = 2) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = (maxWidth / minColumnWidth).toInt().coerceIn(1, maxColumns)
        Row(horizontalArrangement = Arrangement.spacedBy(GAP)) {
            (0 until columns).forEach { column ->
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(GAP)) {
                    cards.filterIndexed { index, _ -> index % columns == column }.forEach { card -> card() }
                }
            }
        }
    }
}

/** A row of a list: hover highlight, a rounded selection, and a ripple when it can be clicked. */
@Composable
fun HoverRow(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    isSelected: Boolean = false,
    padding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
    content: @Composable RowScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val isHovered by interaction.collectIsHoveredAsState()
    val colors = MaterialTheme.colorScheme
    val target = listOf(isSelected to colors.secondaryContainer, (isHovered && onClick != null) to colors.surfaceContainerHigh)
        .firstOrNull { it.first }?.second ?: Color.Transparent
    val background by animateColorAsState(target, label = "row")
    val click = onClick?.let { Modifier.clickable(interactionSource = interaction, indication = ripple(), onClick = it) } ?: Modifier
    Row(
        modifier.fillMaxWidth().clip(ROW_SHAPE).background(background).hoverable(interaction).then(click).padding(padding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ROW_SPACING),
        content = content,
    )
}

private val AVATAR_ACCENTS = listOf(Accent.PRIMARY, Accent.SECONDARY, Accent.TERTIARY)

/** The first letter of [label] on a tonal circle, for what has no icon of its own. */
@Composable
fun LetterAvatar(label: String, size: Dp = 40.dp) {
    val colors = AVATAR_ACCENTS[(label.hashCode() and Int.MAX_VALUE) % AVATAR_ACCENTS.size].colors()
    val letter = label.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?"
    Box(Modifier.size(size).clip(CircleShape).background(colors.container), contentAlignment = Alignment.Center) {
        Text(
            letter,
            style = MaterialTheme.typography.titleLarge.takeIf { size >= 48.dp } ?: MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = colors.onContainer,
        )
    }
}

/** An app's icon, or its letter when the app has none. */
@Composable
fun AppAvatar(icon: ImageBitmap?, label: String, size: Dp = 40.dp) {
    icon?.let { Image(it, contentDescription = null, modifier = Modifier.size(size)) } ?: LetterAvatar(label, size)
}

/** Nothing to show: a big icon on a tinted circle, a title, a line of help and an optional action. */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    body: String? = null,
    accent: Accent = Accent.SECONDARY,
    isCompact: Boolean = false,
    action: (@Composable () -> Unit)? = null,
) {
    val colors = accent.colors()
    val circle = 64.dp.takeIf { isCompact } ?: 96.dp
    Column(
        modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp.takeIf { isCompact } ?: 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(circle).clip(CircleShape).background(colors.container), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = colors.onContainer, modifier = Modifier.size(circle * 0.45f))
        }
        Spacer(Modifier.height(16.dp))
        Text(
            title,
            style = MaterialTheme.typography.titleMedium.takeIf { isCompact } ?: MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        body?.let {
            Spacer(Modifier.height(6.dp))
            Text(
                it,
                Modifier.widthIn(max = 440.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        action?.let {
            Spacer(Modifier.height(20.dp))
            it()
        }
    }
}

/** A message on a tonal card with its icon: errors on the error container, notes on a neutral one. */
@Composable
fun Banner(
    icon: ImageVector,
    text: String,
    modifier: Modifier = Modifier,
    accent: Accent = Accent.ERROR,
    action: @Composable RowScope.() -> Unit = {},
) {
    val colors = accent.colors()
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = colors.container, contentColor = colors.onContainer) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp))
            Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            action()
        }
    }
}

/** Shown until the first reading arrives: a spinner and what is being read. */
@Composable
fun LoadingState(label: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator(Modifier.size(48.dp))
        Spacer(Modifier.height(16.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A small tonal pill with a short text, as a status next to a name. */
@Composable
fun TonalLabel(text: String, accent: Accent, modifier: Modifier = Modifier) {
    val colors = accent.colors()
    Text(
        text,
        modifier.clip(PILL_SHAPE).background(colors.container).padding(horizontal = 10.dp, vertical = 3.dp),
        style = MaterialTheme.typography.labelMedium,
        color = colors.onContainer,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * A number that glides to its new value instead of jumping. The pages show it as a whole number, so only a change
 * of the whole number animates; a reading that moves it by a fraction redraws nothing (#351).
 */
@Composable
fun animateNumber(target: Float): Float = animateFloatAsState(round(target), label = "number").value
