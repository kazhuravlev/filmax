package com.filmax.core.network

import org.koin.core.scope.Scope
import kotlin.experimental.ExperimentalNativeApi

@OptIn(ExperimentalNativeApi::class)
internal actual fun Scope.isDebugBuild(): Boolean = Platform.isDebugBinary
