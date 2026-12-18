package com.filmax.feature.player.common

import com.filmax.core.domain.catalog.model.AudioTrack
import com.filmax.core.domain.catalog.model.MediaTrack
import com.filmax.core.domain.playback.AudioPreference
import com.filmax.core.domain.playback.QualityPreference
import com.filmax.core.domain.playback.TrackLanguage
import com.filmax.core.domain.playback.VoiceKey

internal fun MediaTrack?.streamQualities(): List<StreamQuality> =
    this?.files.orEmpty().mapNotNull { file ->
        listOfNotNull(file.hls4, file.hls, file.http)
            .takeIf { it.isNotEmpty() }
            ?.let { StreamQuality(file.quality, it) }
    }

internal fun List<StreamQuality>.preferred(preference: QualityPreference): StreamQuality? {
    val fixed = when (preference) {
        QualityPreference.Auto -> null
        is QualityPreference.Fixed -> firstOrNull { it.label == preference.label }
    }
    return fixed ?: firstOrNull()
}

internal fun audioDisplay(code: String?): String =
    TrackLanguage.fromCode(code)?.display ?: code?.takeIf { it.isNotBlank() } ?: AudioPreference.Original.label

internal fun audioLanguage(groupIndex: Int, formatLanguage: String?, apiAudios: List<AudioTrack>): String? {
    val meta = apiAudios.firstOrNull { it.index == groupIndex + 1 }
    return meta?.lang ?: formatLanguage
}

internal fun audioLabel(groupIndex: Int, formatLanguage: String?, apiAudios: List<AudioTrack>): String {
    val meta = apiAudios.firstOrNull { it.index == groupIndex + 1 }
    val parts = buildList {
        add(audioDisplay(audioLanguage(groupIndex, formatLanguage, apiAudios)))
        meta?.voiceType?.let { add(it) }
        meta?.voiceAuthor?.let { add(it) }
    }.distinct()
    return "${groupIndex + 1}. ${parts.joinToString(" · ")}"
}

internal fun voiceKey(groupIndex: Int, formatLanguage: String?, apiAudios: List<AudioTrack>): VoiceKey {
    val meta = apiAudios.firstOrNull { it.index == groupIndex + 1 }
    val language = audioLanguage(groupIndex, formatLanguage, apiAudios)
    return VoiceKey(
        listOf(language.orEmpty(), meta?.voiceType.orEmpty(), meta?.voiceAuthor.orEmpty())
            .joinToString("|"),
    )
}

internal fun subtitleLanguageDisplay(code: String?): String =
    TrackLanguage.fromCode(code)?.display ?: code?.takeIf { it.isNotBlank() } ?: "Субтитры"
