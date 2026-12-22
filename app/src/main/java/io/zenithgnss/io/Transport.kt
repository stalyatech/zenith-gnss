package io.zenithgnss.io

/** Two-way byte channel to the receiver (USB or the demo simulator). */
interface Transport {
    val name: String
    fun start(onData: (ByteArray, Int) -> Unit, onError: (String) -> Unit)
    fun write(data: ByteArray)
    fun close()
}
