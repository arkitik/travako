package io.arkitik.travako.starter.processor.core.config

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * Created By [*Ibrahim Al-Tamimi *](https://www.linkedin.com/in/iloom/)
 * Created At 28 8:43 PM, **Tue, December 2021**
 * Project *travako* [arkitik.io](https://arkitik.io)
 */
@ConfigurationProperties(prefix = "arkitik.travako.config")
data class TravakoConfig(
    val serverKey: String,
) {
    companion object {
        const val SERVER_KEY_MAX_LENGTH = 255
    }

    init {
        require(serverKey.isNotBlank()) {
            "arkitik.travako.config.server-key must not be blank"
        }
        require(serverKey.length <= SERVER_KEY_MAX_LENGTH) {
            "arkitik.travako.config.server-key must not exceed $SERVER_KEY_MAX_LENGTH characters"
        }
    }
}
