package io.arkitik.travako.bench

/** Entry point: runs one scenario (or all) and prints a markdown table. `node` is the child of `recovery`. */
public fun main(args: Array<String>) {
    val options = Options.parse(args)
    when (options.scenario) {
        "node" -> holdOneJob(options)
        "idle" -> println(table(idle(options)))
        "fire" -> println(table(fire(options)))
        "latency" -> println(table(latency(options)))
        "recovery" -> println(table(recovery(options)))
        "all" -> println(table(idle(options) + fire(options) + latency(options) + recovery(options)))
        else -> error(Options.USAGE)
    }
}
