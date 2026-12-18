package com.filmax.feature.player.common.di

import com.filmax.core.domain.cache.VideoCacheRepository
import com.filmax.feature.player.common.PlayerScreenModel
import com.filmax.feature.player.common.cache.VideoCache
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.bind
import org.koin.dsl.module

val playerModule = module {
    single { VideoCache(androidContext()) } bind VideoCacheRepository::class
    viewModelOf(::PlayerScreenModel)
}
