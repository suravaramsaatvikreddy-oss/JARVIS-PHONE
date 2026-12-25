package com.jarvis.assistant.wakeword

/** Call from the main thread. stop() must free the microphone. Porcupine or Sherpa plug in here. */
interface WakeWordEngine {
    fun start(onWake: () -> Unit)
    fun stop()
}
