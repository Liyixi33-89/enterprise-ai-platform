package com.example.platform.task.domain.projection;

import com.example.platform.task.domain.projection.TaskStatusAggregation.RunState;
import com.example.platform.task.domain.runtime.TaskStatus;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 多 Run Task 聚合规则单测（DB-007 §17；state-projection.yaml aggregateRules）。
 */
class TaskStatusAggregationTest {

    private static RunState run(String status) {
        return new RunState(status, false, null);
    }

    @Test
    void 单Run按同名映射() {
        assertEquals(TaskStatus.RUNNING, TaskStatusAggregation.aggregate(List.of(run("RUNNING"))));
        assertEquals(TaskStatus.SUCCEEDED, TaskStatusAggregation.aggregate(List.of(run("SUCCEEDED"))));
        assertEquals(TaskStatus.FAILED, TaskStatusAggregation.aggregate(List.of(run("FAILED"))));
        assertEquals(TaskStatus.CANCELED, TaskStatusAggregation.aggregate(List.of(run("CANCELED"))));
    }

    @Test
    void 任一需核验优先WAITING不得宣告终态() {
        assertEquals(TaskStatus.WAITING, TaskStatusAggregation.aggregate(List.of(
                run("SUCCEEDED"), new RunState("WAITING", true, "RECONCILIATION"))));
    }

    @Test
    void 任一取消意图优先CANCEL_REQUESTED() {
        assertEquals(TaskStatus.CANCEL_REQUESTED, TaskStatusAggregation.aggregate(List.of(
                run("RUNNING"), run("CANCEL_REQUESTED"))));
    }

    @Test
    void 任一活跃运行RUNNING() {
        assertEquals(TaskStatus.RUNNING, TaskStatusAggregation.aggregate(List.of(
                run("SUCCEEDED"), run("RUNNING"))));
        assertEquals(TaskStatus.RUNNING, TaskStatusAggregation.aggregate(List.of(
                run("SUCCEEDED"), new RunState("WAITING", false, "APPROVAL"))));
    }

    @Test
    void 全部成功SUCCEEDED() {
        assertEquals(TaskStatus.SUCCEEDED, TaskStatusAggregation.aggregate(List.of(
                run("SUCCEEDED"), run("SUCCEEDED"))));
    }

    @Test
    void 任一失败且无活跃执行FAILED() {
        assertEquals(TaskStatus.FAILED, TaskStatusAggregation.aggregate(List.of(
                run("SUCCEEDED"), run("FAILED"))));
    }

    @Test
    void 全部取消与全部超时() {
        assertEquals(TaskStatus.CANCELED, TaskStatusAggregation.aggregate(List.of(
                run("CANCELED"), run("CANCELED"))));
        assertEquals(TaskStatus.TIMED_OUT, TaskStatusAggregation.aggregate(List.of(
                run("TIMED_OUT"), run("TIMED_OUT"))));
    }

    @Test
    void 空列表退化为CREATED() {
        assertEquals(TaskStatus.CREATED, TaskStatusAggregation.aggregate(List.of()));
    }
}