package io.arkitik.travako

/** Base type of the exceptions Travako throws on purpose. */
public open class TravakoException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

/** A job definition broke a validation rule (data-model.md). The message names the field. */
public class InvalidJobSpec(message: String) : TravakoException(message)

/** The store failed in a way the engine cannot recover from by itself. */
public class StoreFailure(message: String, cause: Throwable? = null) : TravakoException(message, cause)

/** Another live process already uses this runner id in the cluster (registration is refused). */
public class DuplicateRunnerId(message: String) : TravakoException(message)
