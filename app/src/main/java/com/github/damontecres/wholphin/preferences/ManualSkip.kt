package com.github.damontecres.wholphin.preferences

import app.chilifin.player.PlayerPolicy
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

internal val manualSkipSeconds = sliderSeconds("back")
internal val resumeSkipSeconds = sliderSeconds("resumeBack")
internal val autoPlayDelaySeconds = sliderSeconds("delay")

/** Wholphin sliders take evenly spaced seconds. Fail a test if a catalog change needs a different control. */
internal fun sliderSeconds(key: String): LongProgression {
    val choices = PlayerPolicy.choices(key)
    val range = choices.first().toLong()..choices.last().toLong() step (choices[1] - choices.first()).toLong()
    check(range.map { it.toInt() } == choices)
    return range
}

/** Apply the same limits to older stored values and newly selected skips. */
internal fun Duration.manualSkip(): Duration =
    if (this <= Duration.ZERO) {
        PlayerPolicy.defaults.getValue("back").toLong().seconds
    } else {
        coerceIn(manualSkipSeconds.first.seconds, manualSkipSeconds.last.seconds)
    }
