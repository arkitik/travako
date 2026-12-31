package io.arkitik.travako.engine

/** Entry point of the standalone (no Spring) engine: `TravakoEngine.builder()...build()`. */
object TravakoEngine {
    @JvmStatic
    fun builder(): EngineBuilder = EngineBuilder()
}
