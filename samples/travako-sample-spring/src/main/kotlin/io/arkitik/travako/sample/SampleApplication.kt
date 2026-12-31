package io.arkitik.travako.sample

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

@SpringBootApplication
class SampleApplication

// Suppressed on purpose: runApplication takes the arguments as a vararg, so the array has to be spread once at start.
@Suppress("SpreadOperator")
fun main(args: Array<String>) {
    runApplication<SampleApplication>(*args)
}
