package app.chilifin.shared.offline

import kotlin.math.abs

// Pure rules of the PC downloads, shared with the phone where the phone has proven them
// (HandyDownloadLogik.kt): sizes, space, progress thresholds, sync decision, completeness.

object OfflineRules {
    // "Smaller" as on the phone (Henrik: about 4 Mbit/s, at most 1080p).
    const val SMALLER_VIDEO_BITRATE = 3_800_000
    const val SMALLER_AUDIO_BITRATE = 192_000
    const val SMALLER_MAX_WIDTH = 1920
    const val SMALLER_MAX_HEIGHT = 1080

    /** mpv seeks in MPEG-TS without an index, and the server writes it while converting. */
    const val SMALLER_CONTAINER = "ts"
    private const val TS_OVERHEAD = 1.04

    /** The worker stops below this much free space, the dialog warns below estimate + reserve. */
    const val MIN_FREE_BYTES = 200L * 1024 * 1024
    const val RESERVE_BYTES = 500L * 1024 * 1024

    /** Network errors in a row before a download fails; the wait grows by 30 s each time. */
    const val MAX_ATTEMPTS = 5
    const val RETRY_STEP_MS = 30_000L

    /** No byte for this long counts as a lost connection. */
    const val STALL_TIMEOUT_MS = 60_000L

    // Jellyfin's defaults for "started" and "watched" (MinResumePct, MaxResumePct).
    private const val MIN_RESUME = 0.05
    private const val MAX_RESUME = 0.90

    /** Expected size of "smaller": bitrate × runtime; a source below that keeps its own bitrate. */
    fun smallerBytes(runTimeTicks: Long?, sourceBitrate: Long?): Long? {
        val seconds = (runTimeTicks ?: return null).takeIf { it > 0 }?.let { it / 10_000_000.0 } ?: return null
        val target = (SMALLER_VIDEO_BITRATE + SMALLER_AUDIO_BITRATE).toLong()
        val bitrate = if (sourceBitrate != null && sourceBitrate in 1 until target) sourceBitrate else target
        return (bitrate * TS_OVERHEAD * seconds / 8.0).toLong()
    }

    /** "Smaller" is worth offering with an estimate only if it saves more than 10 %. */
    fun smallerSaves(originalBytes: Long?, smallerBytes: Long?): Boolean =
        originalBytes == null || smallerBytes == null || smallerBytes < originalBytes * 0.9

    /** true if [freeBytes] hold [neededBytes] plus the reserve. */
    fun enoughSpace(freeBytes: Long, neededBytes: Long): Boolean = freeBytes >= neededBytes.coerceAtLeast(0) + RESERVE_BYTES

    /** Bytes the active downloads still need, for the space warning of the next dialog. */
    fun outstandingBytes(entries: Collection<OfflineEntry>): Long = entries
        .filter { it.state != OfflineState.DONE && it.state != OfflineState.FAILED }
        .sumOf { e -> ((e.totalBytes ?: e.expectedBytes) - e.loadedBytes).coerceAtLeast(0) }

    /** A new download may only take the place of a missing or failed one, never a queued, paused or finished. */
    fun mayReplace(existing: OfflineEntry?): Boolean = existing == null || existing.state == OfflineState.FAILED

    /** Wait before the next attempt after [attempts] network errors in a row. */
    fun retryDelay(attempts: Int): Long = RETRY_STEP_MS * attempts.coerceIn(1, MAX_ATTEMPTS)

    /** Queue order: oldest request first, a season in episode order. */
    val queueOrder: Comparator<OfflineEntry> = compareBy<OfflineEntry>({ it.createdAt }, { it.order })

    /**
     * What Jellyfin itself would store for a position: under 5 % no resume point, from 90 % on
     * watched with position 0. [ended] (the file ended) counts as watched only past 90 % or
     * without a known runtime, so a file that ends early never marks a title watched.
     */
    fun evaluate(positionTicks: Long, runTimeTicks: Long?, ended: Boolean = false): Pair<Long, Boolean> {
        val runtime = runTimeTicks?.takeIf { it > 0 } ?: return if (ended) 0L to true else positionTicks.coerceAtLeast(0) to false
        val share = positionTicks.toDouble() / runtime
        return when {
            share >= MAX_RESUME -> 0L to true
            share < MIN_RESUME -> 0L to false
            else -> positionTicks to false
        }
    }

    /**
     * The new point after a local playback, or null if nothing changes. A short look (under 5 %)
     * at a watched title changes nothing, as in Jellyfin.
     */
    fun nextPoint(old: ProgressPoint?, itemId: String, positionTicks: Long, played: Boolean, now: Long, mono: MonoStamp?): ProgressPoint? = when {
        old != null && old.positionTicks == positionTicks && old.played == played -> null
        old != null && old.played && !played && positionTicks == 0L -> null
        else -> ProgressPoint(itemId, positionTicks, played, at = maxOf(now, (old?.at ?: 0) + 1), pending = true, mono = mono)
    }

    enum class SyncDecision { SEND, TAKE_SERVER, NOTHING }

    /** Last write wins by time; a newer server state is never overwritten but taken over. */
    fun syncDecision(localAt: Long, pending: Boolean, serverAt: Long?): SyncDecision = when {
        serverAt != null && serverAt > localAt -> SyncDecision.TAKE_SERVER
        pending -> SyncDecision.SEND
        else -> SyncDecision.NOTHING
    }

    /**
     * Dates a pending point on the server's clock while the same process still runs: server time
     * of the sample minus the age of the change. Differences up to 5 s keep the wall clock.
     */
    fun syncTime(point: ProgressPoint, clock: ServerClockSample?): Long {
        val mono = point.mono ?: return point.at
        if (!point.pending || clock == null || mono.run != clock.local.run || mono.elapsedMs !in 0..clock.local.elapsedMs) return point.at
        val corrected = clock.serverMs - (clock.local.elapsedMs - mono.elapsedMs)
        return if (corrected > 0 && abs(corrected - point.at) > 5_000) corrected else point.at
    }

    /**
     * A converted file must cover the runtime: at most 2 % (at least 10 s) shorter. A file whose
     * duration cannot be read never counts as complete; without a known runtime any readable
     * duration does.
     */
    fun smallerComplete(durationMs: Long?, runTimeTicks: Long?): Boolean {
        val duration = durationMs?.takeIf { it > 0 } ?: return false
        val runtime = runTimeTicks?.takeIf { it > 0 }?.div(10_000) ?: return true
        return duration >= runtime - maxOf(10_000L, runtime / 50)
    }

    /** Server and local monotonic time sampled at the same moment. */
    data class ServerClockSample(val local: MonoStamp, val serverMs: Long)
}

/** Duration of MPEG-TS data from its program clock (PCR); same parser as the phone. */
object TsDuration {
    private const val PACKET = 188
    private const val SYNC = 0x47
    private const val WRAP = 1L shl 33

    /** ms between the first PCR in [head] and the last PCR of the same PID in [tail]; null if none. */
    fun millis(head: ByteArray, tail: ByteArray): Long? {
        val first = pcrs(head).firstOrNull() ?: return null
        val last = pcrs(tail).lastOrNull { it.first == first.first } ?: return null
        return Math.floorMod(last.second - first.second, WRAP) / 90
    }

    /** Reads the first and last [window] bytes of [file]. */
    fun ofFile(file: java.nio.file.Path, window: Int = 2 * 1024 * 1024): Long? {
        java.nio.channels.FileChannel.open(file).use { ch ->
            val size = ch.size()
            fun read(at: Long, n: Int): ByteArray {
                val buf = java.nio.ByteBuffer.allocate(n)
                var pos = at
                while (buf.hasRemaining()) {
                    val r = ch.read(buf, pos)
                    if (r < 0) break
                    pos += r
                }
                return buf.array().copyOf(buf.position())
            }
            val n = minOf(size, window.toLong()).toInt()
            return millis(read(0, n), read(size - n, n))
        }
    }

    /** All (PID, PCR base in 90 kHz) in file order; [data] may start in the middle of a packet. */
    fun pcrs(data: ByteArray): List<Pair<Int, Long>> {
        val start = (0 until minOf(PACKET, data.size)).firstOrNull { o ->
            (0 until 3).all { k ->
                val i = o + k * PACKET
                i >= data.size || (data[i].toInt() and 0xff) == SYNC
            } && o + PACKET < data.size
        } ?: return emptyList()
        val out = mutableListOf<Pair<Int, Long>>()
        var p = start
        while (p + PACKET <= data.size) {
            fun b(i: Int) = data[p + i].toInt() and 0xff
            if (b(0) == SYNC) {
                val pid = ((b(1) and 0x1f) shl 8) or b(2)
                val adaptation = (b(3) shr 4) and 0x3
                if ((adaptation == 2 || adaptation == 3) && b(4) >= 7 && (b(5) and 0x10) != 0) {
                    val base = (b(6).toLong() shl 25) or (b(7).toLong() shl 17) or (b(8).toLong() shl 9) or
                        (b(9).toLong() shl 1) or (b(10).toLong() shr 7)
                    out += pid to base
                }
                p += PACKET
            } else {
                p++
            }
        }
        return out
    }
}
