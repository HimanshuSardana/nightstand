package com.nightstand.app.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Pushes locally pending activity deltas and pulls the merged server stats.
 * Both stores are updated only after the request succeeds, so offline reading
 * keeps accumulating in the pending queue until the next sync.
 */
object StatsSync {
    private val mutex = Mutex()

    suspend fun sync(): Boolean = mutex.withLock {
        if (OfflineState.isOffline || !NetworkStatus.connected) return@withLock false
        if (ServerConfig.baseUrl.isBlank()) return@withLock false
        val sentBooks = ReadingStatsStore.pendingSnapshot()
        val sentManga = MangaStatsStore.pendingSnapshot()
        val response = try {
            Api.syncStats(sentBooks, sentManga)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return@withLock false
        }
        ReadingStatsStore.applySynced(response.optJSONObject("books"), sentBooks)
        MangaStatsStore.applySynced(response.optJSONObject("manga"), sentManga)
        true
    }
}
