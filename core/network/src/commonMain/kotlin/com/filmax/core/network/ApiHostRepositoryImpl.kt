package com.filmax.core.network

import com.filmax.core.domain.common.ConnectionFailureHandler
import com.filmax.core.domain.common.ConnectionFailures
import com.filmax.core.domain.network.ApiHostRepository
import com.russhwolf.settings.Settings
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.request.get
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull

const val PRIMARY_API_HOST = "https://api.boramoraboom.ru"

val API_HOSTS = listOf(
    PRIMARY_API_HOST,
    "https://api.srvkp.com",
    "https://api.service-kp.com",
    "https://kpapp.link/api",
)

private const val KEY_API_HOST = "api_host"
private const val DISCOVERY_TIMEOUT_MS = 12_000L

private const val PROBE_PATH = "v1/countries"

class ApiHostRepositoryImpl(
    private val settings: Settings,
    engine: HttpClientEngine,
) : ApiHostRepository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val discoveryLock = Mutex()

    private val probeClient = HttpClient(engine) { expectSuccess = false }

    private val hostState = MutableStateFlow(initialHost())

    override val availableHosts: List<String> = API_HOSTS
    override val currentHost: StateFlow<String> = hostState.asStateFlow()

    init {
        ConnectionFailures.handler = ConnectionFailureHandler { scope.launch { discover() } }
    }

    private fun initialHost(): String =
        settings.getStringOrNull(KEY_API_HOST)
            ?.takeIf { it in API_HOSTS }
            ?: PRIMARY_API_HOST

    override suspend fun selectHost(host: String) {
        settings.putString(KEY_API_HOST, host)
        hostState.value = host
    }

    private suspend fun discover() {
        if (!discoveryLock.tryLock()) return
        try {
            val current = hostState.value
            val firstHealthy = withTimeoutOrNull(DISCOVERY_TIMEOUT_MS) {
                channelFlow {
                    API_HOSTS.forEach { host -> launch { if (isCompatible(host)) send(host) } }
                }.firstOrNull()
            }
            if (firstHealthy != null && hostState.value == current) hostState.value = firstHealthy
        } finally {
            discoveryLock.unlock()
        }
    }

    private suspend fun isCompatible(host: String): Boolean =
        runCatching { probeClient.get("$host/$PROBE_PATH").status }.getOrNull() == HttpStatusCode.Unauthorized
}
