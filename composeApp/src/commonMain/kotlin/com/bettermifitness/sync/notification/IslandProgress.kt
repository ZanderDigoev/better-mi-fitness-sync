package com.bettermifitness.sync.notification

/** Display state for a single sync run. Completed work must never move backwards. */
@ConsistentCopyVisibility
internal data class IslandProgress private constructor(
    val done: Int,
    val total: Int,
    val metric: String,
    val result: Boolean?,
) {
    val percent: Int get() = if (total == 0) 0 else (done.toLong() * 100 / total).toInt()

    fun advance(done: Int, metric: String): IslandProgress =
        if (result != null || done < this.done) this else copy(done = done.coerceAtMost(total), metric = metric)

    fun finish(success: Boolean): IslandProgress =
        copy(done = if (success) total else done, metric = "", result = success)

    companion object {
        fun start(total: Int) = IslandProgress(0, total.coerceAtLeast(0), "", null)
    }
}
