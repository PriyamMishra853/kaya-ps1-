package com.kaya.scamshield.audio

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface AudioFrameSource {
    val mode: AudioMode
    val health: StateFlow<AudioSourceHealth>
    val frames: Flow<AudioFrame>

    fun start(scope: CoroutineScope)
    suspend fun stop()
}
