package com.filmax.core.presentation

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

enum class DataDomain {
    WATCHING,

    BOOKMARKS,
}

object DataInvalidation {
    private val versions = MutableStateFlow<Map<DataDomain, Int>>(emptyMap())

    fun markDirty(vararg domains: DataDomain) {
        versions.update { current -> current + domains.associateWith { (current[it] ?: 0) + 1 } }
    }

    fun version(domain: DataDomain): Int = versions.value[domain] ?: 0
}
