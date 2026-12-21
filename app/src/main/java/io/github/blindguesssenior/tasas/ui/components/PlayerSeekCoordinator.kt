package io.github.blindguesssenior.tasas.ui.components

internal enum class PlayerSeekMode { SYNC, EXACT }

internal data class PlayerSeekCommand(
    val targetMs: Long,
    val mode: PlayerSeekMode,
    val generation: Long = 0L
)

/**
 * Coalesces rapid seek requests so long-GOP videos never build up overlapping
 * EXACT seeks while scrubbing, and tags each command with a monotonic
 * generation so stale completion callbacks cannot mark a newer seek as settled.
 */
internal class PlayerSeekCoordinator(
    private val staleInFlightMs: Long = 1_500L
) {
    var inFlight: Boolean = false
        private set
    var lastCompleted: PlayerSeekCommand? = null
        private set
    var currentGeneration: Long = 0L
        private set
    private var inFlightCommand: PlayerSeekCommand? = null
    private var inFlightStartedAtMs: Long = 0L
    private var pending: PlayerSeekCommand? = null

    fun hasPending(): Boolean = pending != null

    fun isIdle(): Boolean = !inFlight && pending == null

    fun inFlightMode(): PlayerSeekMode? = inFlightCommand?.mode

    fun isExactActive(): Boolean =
        (inFlight && inFlightCommand?.mode == PlayerSeekMode.EXACT) ||
            pending?.mode == PlayerSeekMode.EXACT

    fun request(targetMs: Long, mode: PlayerSeekMode, nowMs: Long): PlayerSeekCommand? {
        if (inFlight && nowMs - inFlightStartedAtMs < staleInFlightMs) {
            pending = PlayerSeekCommand(targetMs, mode, generation = currentGeneration + 1L)
            return null
        }
        return start(targetMs, mode, nowMs)
    }

    fun onSeekComplete(nowMs: Long, generation: Long = currentGeneration): PlayerSeekCommand? {
        if (inFlight && generation != inFlightCommand?.generation) {
            return null
        }
        lastCompleted = inFlightCommand
        val next = pending ?: run {
            inFlight = false
            inFlightCommand = null
            return null
        }
        pending = null
        return start(next.targetMs, next.mode, nowMs)
    }

    fun flushIfStale(nowMs: Long): PlayerSeekCommand? {
        val next = pending ?: return null
        if (inFlight && nowMs - inFlightStartedAtMs < staleInFlightMs) return null
        pending = null
        return start(next.targetMs, next.mode, nowMs)
    }

    fun reset() {
        inFlight = false
        inFlightCommand = null
        lastCompleted = null
        inFlightStartedAtMs = 0L
        pending = null
    }

    private fun start(targetMs: Long, mode: PlayerSeekMode, nowMs: Long): PlayerSeekCommand {
        val cmd = PlayerSeekCommand(targetMs, mode, generation = ++currentGeneration)
        inFlight = true
        inFlightCommand = cmd
        inFlightStartedAtMs = nowMs
        pending = null
        return cmd
    }
}
