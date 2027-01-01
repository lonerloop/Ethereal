package com.music.etherealv2.playback.smart

import kotlin.math.roundToLong

enum class TransitionStyle {

    EQUAL_POWER,

    GAPLESS,

    DJ_BLEND,

    DJ_FILTER,
}

data class TransitionPlan(

    val markerVisible: Boolean = false,

    val reason: String = "",
    val transitionStart: Double = 0.0,
    val transitionEnd: Double = 0.0,

    val fadeSeconds: Double = 0.0,
    val transitionStyle: TransitionStyle = TransitionStyle.EQUAL_POWER,

    val incomingCueTime: Double = 0.0,

    val incomingPlaybackRate: Double = 1.0,

    val outgoingPlaybackRate: Double = 1.0,

    val transitionBeats: Int = 0,

    val bassSwap: Boolean = false,

    val beatSeconds: Double = 0.0,

    val echoSeconds: Double = 0.0,

    val policyReasons: List<String> = emptyList(),

    val mixStyle: String = "",

    val mixStyleName: String = "",

    val inStartFraction: Double = 0.0,
) {
    val fadeMs: Long get() = (fadeSeconds * 1000).roundToLong()
}

const val ECHO_REPEATS = 5

const val MAX_ECHO_SECONDS = 1.0

fun echoTailSeconds(echoSeconds: Double): Double = echoSeconds * ECHO_REPEATS
