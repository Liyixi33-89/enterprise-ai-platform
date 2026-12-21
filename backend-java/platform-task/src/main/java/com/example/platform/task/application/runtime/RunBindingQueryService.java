package com.example.platform.task.application.runtime;

import com.example.platform.task.domain.projection.RunProjectionRepository;
import com.example.platform.task.domain.projection.RunProjectionRepository.RunRef;

import java.util.Objects;
import java.util.Optional;

/**
 * Run 绑定查询实现（task 模块公开 Application API）。
 */
public class RunBindingQueryService implements RunBindingQuery {

    private final RunProjectionRepository repository;

    public RunBindingQueryService(RunProjectionRepository repository) {
        this.repository = Objects.requireNonNull(repository, "repository");
    }

    @Override
    public Optional<RunBinding> find(long tenantId, long runId) {
        return repository.findRun(tenantId, runId)
                .map((RunRef r) -> new RunBinding(r.id(), r.taskId(), r.manifestHash()));
    }
}