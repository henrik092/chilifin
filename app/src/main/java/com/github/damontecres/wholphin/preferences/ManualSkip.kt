package com.github.damontecres.wholphin.preferences

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

internal val manualSkipSeconds = 5L..60L

/** Apply the same limits to older stored values and newly selected skips. */
internal fun Duration.manualSkip(): Duration =
    if (this <= Duration.ZERO) 10.seconds else coerceIn(manualSkipSeconds.first.seconds, manualSkipSeconds.last.seconds)
