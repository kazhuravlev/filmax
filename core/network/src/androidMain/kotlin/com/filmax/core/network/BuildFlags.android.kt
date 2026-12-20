package com.filmax.core.network

import android.content.pm.ApplicationInfo
import org.koin.android.ext.koin.androidContext
import org.koin.core.scope.Scope

// The KMP Android library plugin has no build types and no BuildConfig,
// so the flag comes from the host application.
internal actual fun Scope.isDebugBuild(): Boolean =
    androidContext().applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
