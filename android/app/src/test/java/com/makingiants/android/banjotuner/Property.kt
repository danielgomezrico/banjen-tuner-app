package com.makingiants.android.banjotuner

import kotlin.random.Random

/** Runs [check] on [runs] random cases. A failure names its seed: pass it as [only] to replay that case alone. */
fun property(
    runs: Int = 300,
    only: Int? = null,
    check: (Random) -> Unit,
) = (only?.let(::listOf) ?: (1..runs).toList()).forEach { seed ->
    try {
        check(Random(seed))
    } catch (e: Throwable) {
        throw AssertionError("seed $seed: ${e.message}", e)
    }
}

fun Random.between(
    from: Double,
    to: Double,
) = nextDouble(from, to)
