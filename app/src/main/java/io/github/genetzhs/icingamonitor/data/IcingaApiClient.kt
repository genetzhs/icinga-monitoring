package io.github.genetzhs.icingamonitor.data

import io.github.genetzhs.icingamonitor.domain.AckOptions
import io.github.genetzhs.icingamonitor.domain.DowntimeOptions
import io.github.genetzhs.icingamonitor.domain.IcingaProblem
import io.github.genetzhs.icingamonitor.domain.MasterConfig
import io.github.genetzhs.icingamonitor.domain.MasterCredentials
import io.github.genetzhs.icingamonitor.domain.Severity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

class IcingaApiClient {

    companion object {
        private val COMMON_ATTRS = listOf(
            "__name", "state", "state_type", "acknowledgement", "downtime_depth",
            "check_attempt", "max_check_attempts", "last_check", "last_state_change",
            "last_check_result", "flapping", "last_reachable"
        )
        val HOST_ATTRS = COMMON_ATTRS
        val SERVICE_ATTRS = COMMON_ATTRS + listOf("host_name", "display_name", "name")

        // Icinga permission strings are globs such as "*" or "actions/*"; an optional filter may follow.
        fun permissionMatches(permission: String, wanted: String): Boolean {
            val glob = permission.substringBefore(' ').trim()
            val regex = Regex(glob.split('*').joinToString(".*") { Regex.escape(it) })
            return regex.matches(wanted)
        }
    }

    private val json = Json { ignoreUnknownKeys = true }

    data class FetchResult(
        val problems: List<IcingaProblem>,
        val latencyMs: Long
    )

    suspend fun fetchProblems(
        master: MasterConfig,
        creds: MasterCredentials,
        exclusionRegex: Regex?
    ): FetchResult = withContext(Dispatchers.IO) {
        require(creds.username.isNotBlank() && creds.password.isNotBlank()) {
            "Missing API credentials for ${master.host}"
        }

        val startMs = System.currentTimeMillis()
        val client = buildPinnedClient(master.host, master.sha256Fingerprint)
        val authHeader = Credentials.basic(creds.username, creds.password)

        val hostsJson = executeGet(
            client, authHeader, master,
            pathSegments = listOf("v1", "objects", "hosts"),
            filter = "host.state!=0",
            attrs = HOST_ATTRS
        )
        val servicesJson = executeGet(
            client, authHeader, master,
            pathSegments = listOf("v1", "objects", "services"),
            filter = "service.state!=0",
            attrs = SERVICE_ATTRS
        )

        val problems = mutableListOf<IcingaProblem>()
        problems += parseHosts(hostsJson, master)
        problems += parseServices(servicesJson, master, exclusionRegex)

        val latency = System.currentTimeMillis() - startMs
        FetchResult(problems = problems, latencyMs = latency)
    }

    suspend fun testConnection(master: MasterConfig, creds: MasterCredentials): Result<Long> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(creds.username.isNotBlank() && creds.password.isNotBlank()) {
                    "Username and password required"
                }
                val startMs = System.currentTimeMillis()
                val client = buildPinnedClient(master.host, master.sha256Fingerprint)
                val authHeader = Credentials.basic(creds.username, creds.password)
                executeGet(
                    client, authHeader, master,
                    pathSegments = listOf("v1", "status", "IcingaApplication"),
                    filter = null
                )
                System.currentTimeMillis() - startMs
            }
        }

    suspend fun fetchCertificateSha256(host: String, port: Int): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                var capturedFp: String? = null
                val trustAll = object : X509TrustManager {
                    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {}
                    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                        if (chain.isNotEmpty()) {
                            capturedFp = sha256Hex(chain[0])
                        }
                    }
                    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
                }
                val sslCtx = SSLContext.getInstance("TLS").apply {
                    init(null, arrayOf<TrustManager>(trustAll), SecureRandom())
                }
                val client = OkHttpClient.Builder()
                    .sslSocketFactory(sslCtx.socketFactory, trustAll)
                    .hostnameVerifier { _, _ -> true }
                    .connectTimeout(10, TimeUnit.SECONDS)
                    .readTimeout(10, TimeUnit.SECONDS)
                    .build()

                val url = HttpUrl.Builder()
                    .scheme("https")
                    .host(host)
                    .port(port)
                    .addPathSegments("v1")
                    .build()

                client.newCall(Request.Builder().url(url).get().build()).execute().close()
                capturedFp ?: error("No certificate received from $host:$port")
            }
        }

    suspend fun acknowledgeProblem(
        master: MasterConfig,
        creds: MasterCredentials,
        problem: IcingaProblem,
        options: AckOptions = AckOptions()
    ): Result<Unit> = executeAction(
        master = master,
        creds = creds,
        action = "acknowledge-problem",
        problem = problem,
        payload = JSONObject().apply {
            put("type", if (problem.isHostProblem) "Host" else "Service")
            put("filter", buildObjectFilter(problem))
            put("author", creds.username.ifBlank { "nagstamon-mobile" })
            put("comment", options.comment.ifBlank { "Acknowledged from Icinga Pulse" })
            put("sticky", options.sticky)
            put("notify", options.notify)
            options.expireMinutes?.let { put("expiry", System.currentTimeMillis() / 1000L + it * 60L) }
        }
    )

    suspend fun scheduleDowntime(
        master: MasterConfig,
        creds: MasterCredentials,
        problem: IcingaProblem,
        options: DowntimeOptions = DowntimeOptions()
    ): Result<Unit> {
        val now = System.currentTimeMillis() / 1000L
        return executeAction(
            master = master,
            creds = creds,
            action = "schedule-downtime",
            problem = problem,
            payload = JSONObject().apply {
                put("type", if (problem.isHostProblem) "Host" else "Service")
                put("filter", buildObjectFilter(problem))
                put("start_time", now)
                put("end_time", now + options.durationMinutes * 60L)
                put("author", creds.username.ifBlank { "nagstamon-mobile" })
                put("comment", options.comment.ifBlank { "Scheduled downtime from Icinga Pulse" })
                put("fixed", true)
                if (problem.isHostProblem && options.includeServices) put("all_services", true)
            }
        )
    }

    suspend fun rescheduleCheck(
        master: MasterConfig,
        creds: MasterCredentials,
        problem: IcingaProblem
    ): Result<Unit> = executeAction(
        master = master,
        creds = creds,
        action = "reschedule-check",
        problem = problem,
        payload = JSONObject().apply {
            put("type", if (problem.isHostProblem) "Host" else "Service")
            put("filter", buildObjectFilter(problem))
            put("force_check", true)
        }
    )

    private fun buildObjectFilter(problem: IcingaProblem): String {
        val escHost = problem.hostName.replace("\"", "\\\"")
        return if (problem.isHostProblem) {
            "host.name==\"$escHost\""
        } else {
            // service.name is the unique object name; display_name may be shared or renamed
            val svc = problem.serviceObjectName.ifEmpty { problem.serviceName }
            val escSvc = svc.replace("\"", "\\\"")
            "host.name==\"$escHost\" && service.name==\"$escSvc\""
        }
    }

    private suspend fun executeAction(
        master: MasterConfig,
        creds: MasterCredentials,
        action: String,
        problem: IcingaProblem,
        payload: JSONObject
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val client = buildPinnedClient(master.host, master.sha256Fingerprint)
            val authHeader = Credentials.basic(creds.username, creds.password)
            val url = HttpUrl.Builder()
                .scheme("https")
                .host(master.host)
                .port(master.apiPort)
                .addPathSegment("v1")
                .addPathSegment("actions")
                .addPathSegment(action)
                .build()

            val body = payload.toString().toRequestBody("application/json".toMediaType())
            val req = Request.Builder()
                .url(url)
                .header("Authorization", authHeader)
                .header("Accept", "application/json")
                .post(body)
                .build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val errBody = resp.body?.string().orEmpty().take(120)
                    error("Action $action failed (${resp.code}): $errBody")
                }
            }
        }
    }

    private val pushClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    /**
     * Whether the API user may acknowledge problems (GET /v1 lists the user's permissions).
     * Null when it could not be determined; callers then keep the action available.
     */
    suspend fun canAcknowledge(master: MasterConfig, creds: MasterCredentials): Boolean? =
        withContext(Dispatchers.IO) {
            runCatching {
                val client = buildPinnedClient(master.host, master.sha256Fingerprint)
                val root = executeGet(client, Credentials.basic(creds.username, creds.password), master, listOf("v1"), null)
                val perms = ((root["results"] as? JsonArray)?.firstOrNull() as? JsonObject)
                    ?.get("permissions") as? JsonArray ?: return@runCatching null
                perms.any { el ->
                    val p = (el as? JsonPrimitive)?.content ?: return@any false
                    permissionMatches(p, "actions/acknowledge-problem")
                }
            }.getOrNull()
        }

    fun sendPushRelay(relayUrl: String, title: String, message: String, highPriority: Boolean) {
        if (relayUrl.isBlank()) return
        runCatching {
            val client = pushClient
            val req = Request.Builder()
                .url(relayUrl.trim())
                .header("Title", title)
                .header("Priority", if (highPriority) "urgent" else "default")
                .post(message.toRequestBody("text/plain".toMediaType()))
                .build()
            client.newCall(req).execute().close()
        }
    }

    private fun executeGet(
        client: OkHttpClient,
        authHeader: String,
        master: MasterConfig,
        pathSegments: List<String>,
        filter: String?,
        attrs: List<String> = emptyList()
    ): JsonObject {
        val urlBuilder = HttpUrl.Builder()
            .scheme("https")
            .host(master.host)
            .port(master.apiPort)
        pathSegments.forEach { urlBuilder.addPathSegment(it) }
        if (filter != null) {
            urlBuilder.addQueryParameter("filter", filter)
        }
        // Only the attributes we parse: a full object dump is several KB per problem.
        attrs.forEach { urlBuilder.addQueryParameter("attrs", it) }

        val req = Request.Builder()
            .url(urlBuilder.build())
            .header("Authorization", authHeader)
            .header("Accept", "application/json")
            .get()
            .build()

        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            // Icinga2 returns 404 {"error":404,"status":"No objects found."} when query matches 0 objects
            if (resp.code == 404 && body.contains("No objects found", ignoreCase = true)) {
                return JsonObject(mapOf("results" to JsonArray(emptyList())))
            }
            if (resp.code == 401 || resp.code == 403) {
                error("Auth failed (${resp.code}) on ${master.host}")
            }
            if (!resp.isSuccessful) {
                error("HTTP ${resp.code} from ${master.host}")
            }
            return json.parseToJsonElement(body).jsonObject
        }
    }

    private fun parseHosts(
        root: JsonObject,
        master: MasterConfig
    ): List<IcingaProblem> {
        val results = (root["results"] as? JsonArray) ?: return emptyList()
        val list = mutableListOf<IcingaProblem>()
        for (el in results) {
            val attrs = ((el as? JsonObject)?.get("attrs") as? JsonObject) ?: continue
            val hostName = attrs.str("__name") ?: continue
            val state = attrs.int("state") ?: 0
            if (state == 0) continue

            val ack = (attrs.int("acknowledgement") ?: 0) != 0
            val dtDepth = attrs.int("downtime_depth") ?: 0
            // downtime_depth only counts downtimes that are in effect now (not future scheduled ones)
            val inDowntime = dtDepth > 0

            val stateType = attrs.int("state_type") ?: 1
            val attempt = attrs.int("check_attempt") ?: 1
            val maxAttempts = attrs.int("max_check_attempts") ?: 1
            val lastCheck = attrs.longEpoch("last_check")
            val lastChange = attrs.longEpoch("last_state_change")
            val output = (attrs["last_check_result"] as? JsonObject)?.str("output")
                ?.replace("\n", " ")?.trim().orEmpty()

            list += IcingaProblem(
                key = "${master.id}|$hostName!host-down",
                masterId = master.id,
                masterHost = master.host,
                masterWebUrl = master.webUrl,
                hostName = hostName,
                serviceName = "Host Check",
                isHostProblem = true,
                severity = Severity.DOWN,
                isHard = stateType == 1,
                attempt = attempt,
                maxAttempts = maxAttempts,
                isAcknowledged = ack,
                inDowntime = inDowntime,
                output = output.ifEmpty { "Host unreachable" },
                lastCheckEpochSec = lastCheck,
                lastStateChangeEpochSec = lastChange,
                isFlapping = attrs.bool("flapping"),
                isUnreachable = (attrs["last_reachable"] as? JsonPrimitive)?.content == "false"
            )
        }
        return list
    }

    private fun parseServices(
        root: JsonObject,
        master: MasterConfig,
        exclusionRegex: Regex?
    ): List<IcingaProblem> {
        val results = (root["results"] as? JsonArray) ?: return emptyList()
        val list = mutableListOf<IcingaProblem>()
        for (el in results) {
            val attrs = ((el as? JsonObject)?.get("attrs") as? JsonObject) ?: continue
            val fullName = attrs.str("__name") ?: continue
            val hostName = attrs.str("host_name") ?: fullName.substringBefore("!")
            val displayName = attrs.str("display_name") ?: fullName.substringAfter("!", fullName)

            if (exclusionRegex != null && exclusionRegex.containsMatchIn(displayName)) {
                continue
            }

            val state = attrs.int("state") ?: 0
            val severity = when (state) {
                1 -> Severity.WARNING
                2 -> Severity.CRITICAL
                3 -> Severity.UNKNOWN
                else -> continue
            }

            val ack = (attrs.int("acknowledgement") ?: 0) != 0
            val dtDepth = attrs.int("downtime_depth") ?: 0
            val inDowntime = dtDepth > 0

            val stateType = attrs.int("state_type") ?: 1
            val attempt = attrs.int("check_attempt") ?: 1
            val maxAttempts = attrs.int("max_check_attempts") ?: 1
            val lastCheck = attrs.longEpoch("last_check")
            val lastChange = attrs.longEpoch("last_state_change")
            val output = (attrs["last_check_result"] as? JsonObject)?.str("output")
                ?.replace("\n", " ")?.trim().orEmpty()

            list += IcingaProblem(
                key = "${master.id}|$fullName",
                masterId = master.id,
                masterHost = master.host,
                masterWebUrl = master.webUrl,
                hostName = hostName,
                serviceName = displayName,
                serviceObjectName = attrs.str("name") ?: fullName.substringAfter("!", fullName),
                isHostProblem = false,
                severity = severity,
                isHard = stateType == 1,
                attempt = attempt,
                maxAttempts = maxAttempts,
                isAcknowledged = ack,
                inDowntime = inDowntime,
                output = output.ifEmpty { "No output" },
                lastCheckEpochSec = lastCheck,
                lastStateChangeEpochSec = lastChange,
                isFlapping = attrs.bool("flapping"),
                isUnreachable = (attrs["last_reachable"] as? JsonPrimitive)?.content == "false"
            )
        }
        return list
    }

    /** Clients are reused per (host, pin) so connections and TLS sessions survive between polls. */
    private val clientCache = java.util.concurrent.ConcurrentHashMap<String, OkHttpClient>()

    private fun buildPinnedClient(expectedHost: String, expectedFp: String): OkHttpClient {
        val normalizedExpected = expectedFp.replace(":", "").uppercase()
        return clientCache.getOrPut("${expectedHost.lowercase()}|$normalizedExpected") {
            createPinnedClient(expectedHost, normalizedExpected)
        }
    }

    private fun createPinnedClient(expectedHost: String, normalizedExpected: String): OkHttpClient {
        if (normalizedExpected.isBlank()) {
            // Standard system CA verification if user clears fingerprint
            return OkHttpClient.Builder()
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .build()
        }

        val pinningTm = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {}
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                if (chain.isEmpty()) throw CertificateException("Empty server cert chain")
                val leafFp = sha256Hex(chain[0]).replace(":", "").uppercase()
                if (leafFp != normalizedExpected) {
                    throw CertificateException("TLS pin mismatch for $expectedHost")
                }
            }
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }

        val sslCtx = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(pinningTm), SecureRandom())
        }

        return OkHttpClient.Builder()
            .sslSocketFactory(sslCtx.socketFactory, pinningTm)
            .hostnameVerifier(HostnameVerifier { hostname, _ ->
                hostname.equals(expectedHost, ignoreCase = true)
            })
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    private fun sha256Hex(cert: X509Certificate): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(cert.encoded)
        return digest.joinToString(":") { "%02X".format(it) }
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

    private fun JsonObject.bool(key: String): Boolean =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content == "true"

    private fun JsonObject.int(key: String): Int? =
        this[key]?.let { runCatching { it.jsonPrimitive.intOrNull }.getOrNull() }

    private fun JsonObject.longEpoch(key: String): Long =
        this[key]?.let { runCatching { it.jsonPrimitive.doubleOrNull?.toLong() }.getOrNull() } ?: 0L
}
