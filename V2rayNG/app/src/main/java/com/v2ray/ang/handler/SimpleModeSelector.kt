package com.v2ray.ang.handler

import com.v2ray.ang.AppConfig

/**
 * Pure, deterministic rules for the "simple mode for parents".
 *
 * No Android dependencies, no storage access: the caller snapshots servers
 * (guid / remark / host / known delay) and asks which one to use.
 * Covered by JVM unit tests; UI and ViewModel only orchestrate.
 */
data class SimpleServerSnapshot(
    val guid: String,
    val remark: String = "",
    val serverHost: String = "",
    val delayMillis: Long = 0L
)

object SimpleModeSelector {

    const val REGION_LV = "LV"
    const val REGION_LT = "LT"
    const val REGION_EE = "EE"
    const val REGION_FI = "FI"
    const val REGION_SE = "SE"
    const val REGION_DE = "DE"
    const val REGION_NL = "NL"
    const val REGION_PL = "PL"
    const val REGION_RU = "RU"

    /** Display order for the region picker. AUTO is always first. */
    val regionOrder: List<String> = listOf(
        AppConfig.SIMPLE_REGION_AUTO,
        REGION_LV, REGION_LT, REGION_EE, REGION_FI,
        REGION_SE, REGION_DE, REGION_NL, REGION_PL,
        REGION_RU, AppConfig.SIMPLE_REGION_OTHER
    )

    /** Priority inside AUTO mode: Baltic states and Finland first, then the rest. */
    private val autoPriority: Map<String, Int> = mapOf(
        REGION_LV to 0,
        REGION_LT to 1,
        REGION_EE to 2,
        REGION_FI to 3,
        REGION_SE to 4,
        REGION_DE to 5,
        REGION_NL to 6,
        REGION_PL to 7,
        AppConfig.SIMPLE_REGION_OTHER to 8,
        REGION_RU to 1000
    )

    fun priorityOf(region: String): Int = autoPriority[region] ?: 9

    private fun norm(text: String): String = text.lowercase()

    /** Conservative RU detection: remark or host clearly pointing at Russia. */
    fun isRussian(remark: String, serverHost: String = ""): Boolean {
        val r = norm(remark)
        val h = norm(serverHost)
        if (h == "ru" || h.endsWith(".ru") || h.endsWith(".su")) return true
        val markers = listOf(
            "russia", "russian", "росси", "москв", "moscow", "msk",
            "петербург", "piter", "spb", "kazan", "казань",
            "novosibirsk", "ekaterinburg", "ekb", "samara", "krasnodar",
            "\uD83C\uDDF7\uD83C\uDDFA"
        )
        if (markers.any { it in r || (it.length > 3 && it in h) }) return true
        // Short codes only with separators to avoid false positives like "frankfurt".
        val shortRu = listOf("-ru-", "-ru ", " ru ", "(ru)", "[ru]", "|ru|", "_ru_", ".ru-")
        return shortRu.any { it in r }
    }

    /** Best-effort region guess from the remark/host. Never throws. */
    fun detectRegion(remark: String, serverHost: String = ""): String {
        if (isRussian(remark, serverHost)) return REGION_RU
        val text = norm("$remark $serverHost")
        fun has(vararg keys: String) = keys.any { it in text }
        return when {
            has("latvia", "латви", "riga", "\uD83C\uDDF1\uD83C\uDDFB") -> REGION_LV
            has("lithuania", "литв", "vilnius", "\uD83C\uDDF1\uD83C\uDDF9") -> REGION_LT
            has("estonia", "эстони", "tallinn", "\uD83C\uDDEA\uD83C\uDDEA") -> REGION_EE
            has("finland", "финлянд", "helsinki", "\uD83C\uDDEB\uD83C\uDDEE") -> REGION_FI
            has("sweden", "швеци", "stockholm", "\uD83C\uDDF8\uD83C\uDDEA") -> REGION_SE
            has("germany", "германи", "frankfurt", "berlin", "falkenstein", "nuremberg", "\uD83C\uDDE9\uD83C\uDDEA") -> REGION_DE
            has("netherlands", "нидерланд", "amsterdam", "rotterdam", "\uD83C\uDDF3\uD83C\uDDF1") -> REGION_NL
            has("poland", "польш", "warsaw", "\uD83C\uDDF5\uD83C\uDDF1") -> REGION_PL
            else -> AppConfig.SIMPLE_REGION_OTHER
        }
    }

    /**
     * Filters snapshots by region. AUTO excludes Russia, a concrete region
     * keeps only that region. Unknown region code behaves like AUTO.
     */
    fun filterByRegion(
        servers: List<SimpleServerSnapshot>,
        region: String
    ): List<SimpleServerSnapshot> {
        val normalized = region.uppercase()
        if (normalized == AppConfig.SIMPLE_REGION_AUTO || normalized !in regionOrder) {
            return servers.filter { detectRegion(it.remark, it.serverHost) != REGION_RU }
        }
        return servers.filter { detectRegion(it.remark, it.serverHost) == normalized }
    }

    /**
     * Picks the best server: known positive delay first, ordered by
     * (AUTO priority, delay). Returns null when nothing usable exists.
     *
     * @param maxDelayMillis upper bound for "plus minus normal ping"; default 5s.
     */
    fun pickBest(
        servers: List<SimpleServerSnapshot>,
        region: String,
        maxDelayMillis: Long = 5000L
    ): SimpleServerSnapshot? {
        val inScope = filterByRegion(servers, region)
        val usable = inScope.filter { it.delayMillis > 0 && it.delayMillis <= maxDelayMillis }
        if (usable.isEmpty()) return null
        val auto = region.uppercase() == AppConfig.SIMPLE_REGION_AUTO || region.uppercase() !in regionOrder
        return if (auto) {
            usable.minWithOrNull(
                compareBy(
                    { priorityOf(detectRegion(it.remark, it.serverHost)) },
                    { it.delayMillis }
                )
            )
        } else {
            usable.minByOrNull { it.delayMillis }
        }
    }

    /** Any candidate with a plausible ping, used before subscription refresh. */
    fun firstUsable(
        servers: List<SimpleServerSnapshot>,
        maxDelayMillis: Long = 5000L
    ): SimpleServerSnapshot? = pickBest(servers, AppConfig.SIMPLE_REGION_AUTO, maxDelayMillis)

    /**
     * Best N servers for the fast path: region-filtered, known positive delay,
     * ordered by (AUTO priority, delay). The caller re-tests them and applies
     * its own freshness threshold.
     */
    fun topN(servers: List<SimpleServerSnapshot>, region: String, n: Int): List<SimpleServerSnapshot> {
        if (n <= 0) return emptyList()
        val usable = filterByRegion(servers, region).filter { it.delayMillis > 0 }
        val auto = region.uppercase() == AppConfig.SIMPLE_REGION_AUTO || region.uppercase() !in regionOrder
        val ordered = if (auto) {
            usable.sortedWith(
                compareBy(
                    { priorityOf(detectRegion(it.remark, it.serverHost)) },
                    { it.delayMillis }
                )
            )
        } else {
            usable.sortedBy { it.delayMillis }
        }
        return ordered.take(n)
    }

    enum class Quality { NONE, EXCELLENT, GOOD, MEDIUM, POOR }

    fun qualityFor(delayMillis: Long, isRunning: Boolean): Quality {
        if (!isRunning || delayMillis <= 0) return Quality.NONE
        return when {
            delayMillis < 300 -> Quality.EXCELLENT
            delayMillis < 700 -> Quality.GOOD
            delayMillis < 1500 -> Quality.MEDIUM
            else -> Quality.POOR
        }
    }
}
