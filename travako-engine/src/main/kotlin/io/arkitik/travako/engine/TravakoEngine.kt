package io.arkitik.travako.engine

/** Entry point of the standalone (no Spring) engine: `TravakoEngine.builder()...build()`. */
public object TravakoEngine {
    @JvmStatic
    public fun builder(): EngineBuilder = EngineBuilder()
}
