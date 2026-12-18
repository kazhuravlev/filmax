package com.filmax.feature.player.tv

import com.filmax.core.domain.catalog.model.MediaTrack

internal data class PlayerChoice(val label: String, val shortValue: String)

internal enum class SettingsAction(val label: String) {
    Preset("Пресет"),
    Quality("Качество"),
    Audio("Аудио"),
    Subtitle("Субтитры"),
    Speed("Скорость"),
    Episodes("Серии"),
    NextEpisode("Следующая серия"),
    Details("Описание"),
}

internal class EpisodesPanelData(
    val seasons: List<Pair<Int, List<MediaTrack>>>,
    val currentTrackId: Int?,
    val currentSeasonIndex: Int,
    val currentEpisodeIndex: Int,
    val onPlayEpisode: (season: Int, videoId: Int) -> Unit,
)

@Suppress("LongParameterList")
internal class PlayerActions(
    val items: List<SettingsAction>,
    val options: (SettingsAction) -> List<PlayerChoice>,
    val selected: (SettingsAction) -> PlayerChoice?,
    val onSelect: (SettingsAction, Int) -> Unit,
    val onNextEpisode: () -> Unit,
    val onPreviousEpisode: (() -> Unit)? = null,
    val onOpenDetails: () -> Unit = {},
    val episodes: EpisodesPanelData? = null,
    val enabled: (SettingsAction) -> Boolean = { true },
) {
    val hasNextEpisode: Boolean get() = SettingsAction.NextEpisode in items

    val hasPreviousEpisode: Boolean get() = onPreviousEpisode != null

    fun selectedIndex(action: SettingsAction): Int =
        selected(action)?.let { options(action).indexOf(it) }?.coerceAtLeast(0) ?: 0

    fun isEnabled(action: SettingsAction): Boolean = enabled(action)
}

internal const val PROGRESS_TICK_MS = 1000L

internal const val OVERLAY_AUTO_HIDE_MS = 5_000L

internal const val SCRUB_COMMIT_TIMEOUT_MS = 700L

internal const val SEEK_LABEL_HOLD_MS = 800L

internal const val SEEK_STREAK_WINDOW_MS = 450L

internal const val MILLIS_IN_SECOND = 1000L

internal val SEEK_STEPS_SEC = listOf(10, 10, 20, 30, 60, 90, 120)

internal const val AUTO_NEXT_WINDOW_MS = 20_000L

internal const val AUTO_NEXT_COUNTDOWN_SEC = 5
