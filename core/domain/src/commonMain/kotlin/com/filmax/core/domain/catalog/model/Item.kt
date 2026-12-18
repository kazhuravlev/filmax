package com.filmax.core.domain.catalog.model

data class Item(
    val id: Int,
    val title: String,
    val type: ItemType,
    val year: Int,
    val plot: String,
    val director: String,
    val cast: String,
    val country: String,
    val genres: List<Genre>,
    val rating: ItemRating,
    val posters: Posters,
    val duration: Duration,
    val tracklist: List<MediaTrack>,
    val trailer: Trailer?,
    val inWatchlist: Boolean,
    val finished: Boolean,
    val imdbId: String? = null,
    val views: Int = 0,
    val advert: Boolean = false,
    val quality: Int = 0,
)

fun Item.isSeries(): Boolean = type.isSeries

enum class ItemType(val apiValue: String) {
    MOVIE("movie"),
    SERIES("serial"),
    ANIME("anime"),
    DOCUMENTARY("docuserial"),
    TV("tv"),
    ;

    val isSeries: Boolean
        get() = when (this) {
            SERIES, ANIME, DOCUMENTARY -> true
            MOVIE, TV -> false
        }

    companion object {
        fun from(value: String) = entries.firstOrNull { it.apiValue == value } ?: MOVIE
    }
}

data class Genre(val id: Int, val title: String, val type: String? = null)

data class ItemRating(
    val filmax: Int,
    val filmaxPercentage: String,
    val imdb: String?,
    val kinopoisk: String?,
) {
    val external: Double?
        get() {
            val scores = listOfNotNull(imdb?.toDoubleOrNull(), kinopoisk?.toDoubleOrNull())
            return scores.takeIf { it.isNotEmpty() }?.average()
        }
}

data class Posters(
    val small: String,
    val medium: String,
    val big: String,
    val wide: String?,
)

data class Duration(
    val averageMinutes: Double?,
    val totalMinutes: Int?,
)

data class MediaTrack(
    val id: Int,
    val number: Int,
    val seasonNumber: Int,
    val title: String,
    val thumbnail: String,
    val durationSeconds: Int,
    val files: List<VideoFile>,
    val audios: List<AudioTrack>,
    val subtitles: List<SubtitleTrack>,
    val watchedSeconds: Int = 0,
    val watchStatus: WatchStatus = WatchStatus.NotStarted,
)

fun MediaTrack.watchFraction(): Float = when {
    watchStatus == WatchStatus.Finished -> 1f
    durationSeconds > 0 -> (watchedSeconds.toFloat() / durationSeconds).coerceIn(0f, 1f)
    else -> 0f
}

fun List<MediaTrack>.groupedBySeason(): List<Pair<Int, List<MediaTrack>>> =
    groupBy { it.seasonNumber }
        .map { (number, episodes) -> number to episodes.sortedBy { it.number } }
        .sortedBy { it.first }

enum class WatchStatus(val apiValue: Int) {
    NotStarted(-1),
    InProgress(0),
    Finished(1),
    ;

    companion object {
        fun fromApi(value: Int?): WatchStatus = entries.firstOrNull { it.apiValue == value } ?: NotStarted
    }
}

data class VideoFile(
    val quality: String,
    val hls4: String?,
    val hls: String?,
    val http: String?,
)

data class AudioTrack(
    val id: Int,
    val index: Int,
    val lang: String?,
    val title: String?,
    val channels: Int,
    val voiceType: String? = null,
    val voiceAuthor: String? = null,
)

data class SubtitleTrack(
    val lang: String,
    val url: String,
    val shiftMs: Int,
)

data class Trailer(
    val id: String,
    val url: String,
)
