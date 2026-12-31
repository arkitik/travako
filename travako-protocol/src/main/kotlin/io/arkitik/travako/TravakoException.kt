package io.arkitik.travako

/** Base type of the exceptions Travako throws on purpose. */
open class TravakoException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

/** A job definition broke a validation rule (data-model.md). The message names the field. */
class InvalidJobSpec(message: String) : TravakoException(message)

/** The store failed in a way the engine cannot recover from by itself. */
class StoreFailure(message: String, cause: Throwable? = null) : TravakoException(message, cause)

/** Another live process already uses this runner id in the cluster (registration is refused). */
class DuplicateRunnerId(message: String) : TravakoException(message)
