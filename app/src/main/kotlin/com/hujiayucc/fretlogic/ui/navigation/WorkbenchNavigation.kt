package com.hujiayucc.fretlogic.ui.navigation
import com.hujiayucc.fretlogic.ui.shared.*

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import com.hujiayucc.fretlogic.ui.components.WorkbenchGlyph
import com.hujiayucc.fretlogic.ui.components.WorkbenchIcon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.workbench.WorkbenchPage
import com.hujiayucc.fretlogic.data.BottomNavigationAppearance
import com.hujiayucc.fretlogic.data.BottomNavigationStyle
import com.hujiayucc.fretlogic.ui.theme.LiquidGlassBackdrop
import com.hujiayucc.fretlogic.ui.theme.LocalFretLogicTheme

private val standardNavigationBarHeight = 80.dp
private val floatingTopPadding = 7.dp
private val floatingBottomPadding = 4.dp
private val navigationTopSpacing = 8.dp
private val floatingBottomGap = 6.dp

internal fun navigationBarHeight(style: BottomNavigationStyle): Dp =
    if (style == BottomNavigationStyle.COMPACT) 64.dp else standardNavigationBarHeight

private fun navigationContainerHeight(style: BottomNavigationStyle): Dp =
    navigationBarHeight(style) + navigationTopSpacing +
        if (style == BottomNavigationStyle.COMPACT) 0.dp else floatingTopPadding + floatingBottomPadding

internal fun navigationClearance(style: BottomNavigationStyle): Dp =
    navigationContainerHeight(style) + if (style == BottomNavigationStyle.COMPACT) 0.dp else floatingBottomGap

@Composable
internal fun NavigationPreview(style: BottomNavigationStyle, appearance: BottomNavigationAppearance) {
    val tokens = LocalFretLogicTheme.current
    val label = stringResource(R.string.label_navigation_preview)
    val shape = RoundedCornerShape(14.dp)
    val backdrop = if (appearance.hasLiveBackdrop()) rememberNavigationBackdropSource() else null
    var selectedPage by rememberSaveable { mutableStateOf(WorkbenchPage.EXPLORER) }

    Box(
        Modifier.fillMaxWidth().height(navigationClearance(style) + 28.dp)
            .clip(shape).border(1.dp, tokens.borderColors.last(), shape)
            .semantics { contentDescription = label }
    ) {
        Box(Modifier.matchParentSize().recordNavigationBackdrop(backdrop)) {
            LiquidGlassBackdrop(Modifier.matchParentSize())
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 14.dp, vertical = 48.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
            ) {
                for (chord in listOf("C", "Am", "F", "G")) {
                    Text(
                        chord,
                        Modifier.background(tokens.accentColor.copy(alpha = 0.14f), RoundedCornerShape(7.dp))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        color = tokens.textSecondary,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }
        WorkbenchNavigation(
            style, appearance, selectedPage, Modifier.align(Alignment.BottomCenter), navigationBackdrop = backdrop
        ) { selectedPage = it }
    }
}

@Composable
internal fun NavigationAppearanceSurface(
    appearance: BottomNavigationAppearance,
    modifier: Modifier = Modifier,
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(18.dp),
    backdrop: NavigationBackdropSource? = null,
    page: NavigationBackdropSource? = null,
    floating: Boolean = false,
    defaultBackgroundAlpha: Float = 0.35f,
    clearGlassSurface: Boolean = false,
    content: @Composable BoxScope.() -> Unit
) {
    val tokens = LocalFretLogicTheme.current
    val glass = appearance == BottomNavigationAppearance.LIQUID_GLASS
    val background = when (appearance) {
        BottomNavigationAppearance.DEFAULT -> if (tokens.isDarkChrome) {
            tokens.cardSurface.copy(alpha = (defaultBackgroundAlpha + 0.50f).coerceAtMost(0.95f))
        } else {
            tokens.cardSurface.copy(alpha = (defaultBackgroundAlpha + 0.48f).coerceAtMost(0.95f))
        }
        BottomNavigationAppearance.LIQUID_GLASS,
        BottomNavigationAppearance.GAUSSIAN_BLUR,
        BottomNavigationAppearance.OUTLINE -> Color.Transparent
        BottomNavigationAppearance.FLAT -> tokens.cardSurface
    }
    val border = when {
        glass && !clearGlassSurface -> BorderStroke(1.dp, Brush.linearGradient(listOf(
            Color.White.copy(alpha = if (tokens.isDarkChrome) 0.42f else 0.94f),
            tokens.textSecondary.copy(alpha = 0.16f),
            Color.White.copy(alpha = if (tokens.isDarkChrome) 0.22f else 0.72f)
        )))
        appearance == BottomNavigationAppearance.OUTLINE ->
            BorderStroke(1.dp, tokens.textSecondary.copy(alpha = 0.38f))
        floating && appearance != BottomNavigationAppearance.FLAT ->
            BorderStroke(1.dp, tokens.borderColors.last())
        else -> null
    }
    val overlay = when (appearance) {
        BottomNavigationAppearance.LIQUID_GLASS -> if (clearGlassSurface) {
            Modifier.background(tokens.cardSurface.copy(alpha = 0.54f))
        } else {
            Modifier.background(
                Brush.verticalGradient(
                    0f to Color.White.copy(alpha = if (tokens.isDarkChrome) 0.19f else 0.30f),
                    0.16f to tokens.cardSurface.copy(alpha = 0.64f),
                    0.85f to tokens.cardSurface.copy(alpha = 0.58f),
                    1f to tokens.accentColor.copy(alpha = 0.12f)
                )
            )
        }
        BottomNavigationAppearance.GAUSSIAN_BLUR ->
            Modifier.background(tokens.cardSurface.copy(alpha = if (tokens.isDarkChrome) 0.68f else 0.64f))
        else -> Modifier
    }

    Surface(modifier = modifier, shape = shape, color = background, border = border) {
        Box(Modifier.navigationBackdrop(appearance, backdrop, page).then(overlay)) {
            content()
        }
    }
}

@Composable
internal fun WorkbenchNavigation(
    style: BottomNavigationStyle,
    appearance: BottomNavigationAppearance,
    selectedPage: WorkbenchPage,
    modifier: Modifier = Modifier,
    navigationBackdrop: NavigationBackdropSource? = null,
    navigationPage: NavigationBackdropSource? = null,
    bottomInset: Dp = 0.dp,
    onSelect: (WorkbenchPage) -> Unit
) {
    val tokens = LocalFretLogicTheme.current
    val compact = style == BottomNavigationStyle.COMPACT
    val pill = style == BottomNavigationStyle.FLOATING
    val glass = appearance == BottomNavigationAppearance.LIQUID_GLASS
    val flat = appearance == BottomNavigationAppearance.FLAT
    val outline = appearance == BottomNavigationAppearance.OUTLINE
    val shape = when {
        appearance == BottomNavigationAppearance.LIQUID_GLASS -> CircleShape
        outline -> RoundedCornerShape(14.dp)
        pill -> RoundedCornerShape(if (flat) 12.dp else 22.dp)
        else -> RectangleShape
    }
    val frame = when {
        pill -> modifier.padding(start = 12.dp, end = 12.dp, bottom = floatingBottomGap).widthIn(max = 380.dp)
        glass -> modifier.padding(horizontal = 12.dp)
        outline -> modifier.padding(horizontal = 12.dp)
        else -> modifier
    }
    val itemColors = NavigationBarItemDefaults.colors(
        selectedIconColor = tokens.accentColor,
        selectedTextColor = if (flat || compact && glass) tokens.accentColor else tokens.textPrimary,
        indicatorColor = if (flat) Color.Transparent else tokens.accentColor.copy(alpha = if (glass) 0.24f else 0.22f),
        unselectedIconColor = tokens.textSecondary,
        unselectedTextColor = tokens.textSecondary
    )
    val itemHorizontalPadding = if (glass) 12.dp else 0.dp

    NavigationAppearanceSurface(
        appearance = appearance,
        modifier = frame.fillMaxWidth().height(navigationContainerHeight(style) + bottomInset),
        shape = shape,
        backdrop = navigationBackdrop,
        page = navigationPage,
        floating = pill
    ) {
        NavigationBar(
            windowInsets = WindowInsets(0),
            modifier = Modifier.align(Alignment.BottomCenter)
                .offset(y = -(bottomInset +
                    if (pill) floatingBottomPadding + navigationTopSpacing / 2 else 0.dp))
                .padding(horizontal = itemHorizontalPadding)
                .height(navigationBarHeight(style)),
            containerColor = Color.Transparent,
            tonalElevation = 0.dp
        ) {
            WorkbenchPage.entries.forEach { page ->
                val name = stringResource(page.titleRes)
                val label: @Composable () -> Unit = {
                    Text(name, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (selectedPage == page) FontWeight.Bold else FontWeight.Medium)
                }
                NavigationBarItem(
                    selected = selectedPage == page,
                    onClick = { onSelect(page) },
                    colors = itemColors,
                    icon = if (compact) label else ({ WorkbenchGlyph(page.icon, active = selectedPage == page) }),
                    label = if (compact) null else label
                )
            }
        }
    }
}

internal val WorkbenchPage.titleRes: Int get() = when (this) {
    WorkbenchPage.EXPLORER -> R.string.tab_chords
    WorkbenchPage.HARMONY -> R.string.tab_harmony
    WorkbenchPage.TRANSPOSE -> R.string.tab_transpose
    WorkbenchPage.LAB -> R.string.tab_lab
    WorkbenchPage.SCORES -> R.string.tab_scores
}

private val WorkbenchPage.icon: WorkbenchIcon get() = when (this) {
    WorkbenchPage.EXPLORER -> WorkbenchIcon.Chords
    WorkbenchPage.HARMONY -> WorkbenchIcon.Harmony
    WorkbenchPage.TRANSPOSE -> WorkbenchIcon.Swap
    WorkbenchPage.LAB -> WorkbenchIcon.Progression
    WorkbenchPage.SCORES -> WorkbenchIcon.Score
}

@Composable
internal fun WorkbenchRail(selected: WorkbenchPage, modifier: Modifier, onSelect: (WorkbenchPage) -> Unit) {
    val tokens = LocalFretLogicTheme.current
    Column(
        modifier.background(tokens.cardSurface.copy(alpha = 0.90f))
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical))
            .verticalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        WorkbenchPage.entries.forEach { page ->
            val active = page == selected
            Surface(
                color = if (active) tokens.accentColor.copy(alpha = 0.18f) else Color.Transparent,
                contentColor = if (active) tokens.accentColor else tokens.textSecondary,
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(Modifier.fillMaxWidth().selectable(active, role = Role.Tab) { onSelect(page) }
                    .padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    WorkbenchGlyph(page.icon, active = active)
                    Text(stringResource(page.titleRes), textAlign = TextAlign.Center, maxLines = 2,
                        overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
                }
            }
        }
    }
}
