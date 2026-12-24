package io.arkitik.travako.store

/** What a complete store implements and what the engine builder accepts. No methods of its own. */
public interface TravakoStore : StoreClock, RunnerStore, MaintenanceStore, JobStore, ClaimStore
