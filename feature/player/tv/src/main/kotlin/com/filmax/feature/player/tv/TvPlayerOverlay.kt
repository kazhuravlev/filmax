package com.filmax.feature.player.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.filmax.core.tv.designsystem.TvAccent
import com.filmax.core.tv.designsystem.TvMetrics
import com.filmax.core.tv.designsystem.TvOnAccent
import com.filmax.core.tv.designsystem.TvOnSurface
import com.filmax.core.tv.designsystem.TvOnSurfaceVariant
import com.filmax.core.tv.designsystem.TvOverline
import com.filmax.core.tv.designsystem.TvSurface
import com.filmax.core.tv.designsystem.TvSurfaceContainerHighest

internal fun Modifier.playerPanel(): Modifier = this
    .clip(TvMetrics.PanelShape)
    .background(PlayerControlBackground)
    .border(1.dp, TvSurfaceContainerHighest.copy(alpha = PANEL_ALPHA), TvMetrics.PanelShape)

@Composable
internal fun AutoNextCard(label: String, seconds: Int, modifier: Modifier = Modifier) {
    Column(
        modifier
            .widthIn(max = AutoNextCardMaxWidth)
            .playerPanel()
            .padding(horizontal = 18.dp, vertical = 13.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.titleSmall,
            color = TvOnSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            "Автостарт через $seconds с · OK — сейчас · «Назад» — отмена",
            style = MaterialTheme.typography.labelSmall,
            color = TvOnSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

@Composable
internal fun SubscriptionCard(modifier: Modifier = Modifier) {
    Column(
        modifier
            .widthIn(max = SubscriptionCardMaxWidth)
            .playerPanel()
            .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "Нужна подписка",
            style = MaterialTheme.typography.titleMedium,
            color = TvOnSurface,
            textAlign = TextAlign.Center,
        )
        Text(
            "Просмотр доступен только с активной подпиской — оформите её в аккаунте kino.watch",
            style = MaterialTheme.typography.bodySmall,
            color = TvOnSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

@Composable
internal fun SettingsPopover(
    action: SettingsAction,
    menu: PlayerActions,
    cursor: Int,
    modifier: Modifier = Modifier,
) {
    val options = menu.options(action)
    val current = menu.selected(action)
    val listState = rememberLazyListState()
    val rowHeightPx = with(LocalDensity.current) { PopoverRowHeight.roundToPx() }
    LaunchedEffect(listState, cursor) { listState.keepCursorVisible(cursor, rowHeightPx) }
    Column(
        modifier
            .fillMaxWidth(POPOVER_WIDTH_FRACTION)
            .heightIn(max = LocalConfiguration.current.screenHeightDp.dp * POPOVER_MAX_HEIGHT_FRACTION)
            .playerPanel()
            .padding(12.dp),
    ) {
        TvOverline(action.label, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
        LazyColumn(state = listState, modifier = Modifier.weight(1f, fill = false)) {
            items(options.size) { index ->
                val option = options[index]
                SettingsRow(label = option.label, highlighted = index == cursor, current = option == current)
            }
        }
    }
}

private suspend fun LazyListState.keepCursorVisible(cursor: Int, rowHeightPx: Int) {
    val info = layoutInfo
    if (info.visibleItemsInfo.isEmpty()) {
        scrollToItem(cursor)
        return
    }
    val viewport = info.viewportEndOffset - info.viewportStartOffset
    val row = info.visibleItemsInfo.firstOrNull { it.index == cursor }
    when {
        row == null && cursor < info.visibleItemsInfo.first().index -> animateScrollToItem(cursor)
        row == null -> animateScrollToItem(cursor, scrollOffset = rowHeightPx - viewport)
        row.offset < info.viewportStartOffset -> animateScrollToItem(cursor)
        row.offset + row.size > info.viewportEndOffset ->
            animateScrollToItem(cursor, scrollOffset = rowHeightPx - viewport)
    }
}

@Composable
private fun SettingsRow(label: String, highlighted: Boolean, current: Boolean) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(PopoverRowHeight)
            .clip(MaterialTheme.shapes.small)
            .background(if (highlighted) TvAccent else TvSurface.copy(alpha = 0f))
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Normal,
            color = if (highlighted) TvOnAccent else TvOnSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            overflow = if (highlighted) TextOverflow.Clip else TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .then(if (highlighted) Modifier.basicMarquee(iterations = Int.MAX_VALUE) else Modifier),
        )
        if (current) {
            Icon(
                Icons.Filled.Check,
                contentDescription = null,
                tint = if (highlighted) TvOnAccent else TvAccent,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

private const val PANEL_ALPHA = 0.85f

private val PlayerControlBackground = Color(0xA6000000)

private const val POPOVER_WIDTH_FRACTION = 0.25f
private const val POPOVER_MAX_HEIGHT_FRACTION = 0.6f
private val PopoverRowHeight = 40.dp
private val AutoNextCardMaxWidth = 460.dp
private val SubscriptionCardMaxWidth = 480.dp
