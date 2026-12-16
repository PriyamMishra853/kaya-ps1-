package com.kaya.scamshield.audio

interface VadProcessor {
    val name: String
    fun detectSpeechProbability(frame512: ShortArray): Float
    fun reset()
    fun release()
}
