package dev.yoo.feature.music

import java.util.LinkedHashMap

/**
 * Process-local idempotency gate for database-backed music commands.
 *
 * Only stable WeChat identities are accepted. A missing server and local ID is
 * deliberately not replaced with a content/time key, so two intentional identical
 * commands can never be coalesced by their text alone.
 */
internal class QQMusicCommandGate(
    ttlMs: Long = DEFAULT_TTL_MS,
    maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val nowMs: () -> Long = System::currentTimeMillis
) {
    private val ttlMs = ttlMs.coerceAtLeast(MIN_TTL_MS)
    private val maxEntries = maxEntries.coerceAtLeast(1)
    private val claims = LinkedHashMap<Claim, Long>()
    private val aliases = HashMap<ScopedAlias, Claim>()

    @Synchronized
    fun claim(
        account: String,
        talker: String,
        outgoing: Boolean,
        msgSvrId: Long,
        msgId: Long
    ): Boolean {
        if (account.isBlank() || talker.isBlank()) return false
        if (msgSvrId <= 0L && msgId <= 0L) return false
        val observedAliases = buildSet {
            if (msgSvrId > 0L) add(Alias("svr", msgSvrId))
            if (msgId > 0L) add(Alias("local", msgId))
        }

        val now = nowMs()
        val iterator = claims.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            val insertedAt = entry.value
            if (now >= insertedAt && now - insertedAt >= ttlMs) {
                removeAliases(entry.key)
                iterator.remove()
            }
        }

        val matchingClaims = observedAliases.mapNotNull { alias ->
            aliases[ScopedAlias(account, talker, outgoing, alias)]
        }.distinct()
        if (matchingClaims.isNotEmpty()) {
            // Keep the original local alias when an INSERT/REPLACE later gains its
            // server ID. Each event claim retains at most one alias per ID kind.
            observedAliases.forEach { addAlias(matchingClaims.first(), it) }
            return false
        }

        val claim = Claim(account, talker, outgoing)
        observedAliases.forEach { addAlias(claim, it) }
        claims[claim] = now
        while (claims.size > maxEntries) {
            val oldest = claims.entries.iterator()
            if (!oldest.hasNext()) break
            val evicted = oldest.next().key
            oldest.remove()
            removeAliases(evicted)
        }
        return true
    }

    private fun addAlias(claim: Claim, alias: Alias) {
        if (alias in claim.aliases || claim.aliases.any { it.idKind == alias.idKind }) return
        claim.aliases += alias
        aliases[ScopedAlias(claim.account, claim.talker, claim.outgoing, alias)] = claim
    }

    private fun removeAliases(claim: Claim) {
        claim.aliases.forEach { alias ->
            val scoped = ScopedAlias(claim.account, claim.talker, claim.outgoing, alias)
            if (aliases[scoped] === claim) aliases.remove(scoped)
        }
    }

    private data class Alias(val idKind: String, val id: Long)

    private data class ScopedAlias(
        val account: String,
        val talker: String,
        val outgoing: Boolean,
        val alias: Alias
    )

    private class Claim(
        val account: String,
        val talker: String,
        val outgoing: Boolean,
        val aliases: MutableSet<Alias> = LinkedHashSet()
    )

    companion object {
        const val MIN_TTL_MS = 30_000L
        const val DEFAULT_TTL_MS = 60_000L
        const val DEFAULT_MAX_ENTRIES = 1024
    }
}
