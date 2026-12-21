package com.example.platform.task.domain.runtime;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 状态映射一致性测试：Java 枚举/映射 vs 机器可读契约
 * contracts/state/state-projection.yaml（唯一真源，DEC-API-003 §2.4）。
 */
class ProjectionMappingTest {

    private static final Path CONTRACT = Path.of("..", "..", "contracts", "state", "state-projection.yaml");

    private record Row(String task, String run) {
    }

    /** 解析 state-projection.yaml 的 projectionMapping 段（简单缩进扫描，避免引入 YAML 依赖）。 */
    private static Map<String, Row> parseProjectionMapping() throws Exception {
        String text = Files.readString(CONTRACT);
        int start = text.indexOf("\nprojectionMapping:");
        int end = text.indexOf("\naggregateRules:");
        String block = text.substring(start, end);
        Map<String, Row> rows = new LinkedHashMap<>();
        Matcher m = Pattern.compile(
                "-\\s+execution:\\s*(\\w+)\\s*\\n\\s+task:\\s*(\\w+)\\s*\\n\\s+run:\\s*(\\w+)")
                .matcher(block);
        while (m.find()) {
            rows.put(m.group(1), new Row(m.group(2), m.group(3)));
        }
        return rows;
    }

    @Test
    void 执行层状态枚举与契约一致() throws Exception {
        Map<String, Row> rows = parseProjectionMapping();
        assertEquals(11, rows.size(), "契约 projectionMapping 应覆盖 11 个执行态");
        assertEquals(11, ExecutionStatus.values().length, "ExecutionStatus 应为 11 态");
        for (ExecutionStatus s : ExecutionStatus.values()) {
            assertTrue(rows.containsKey(s.name()), "契约缺少执行态: " + s);
        }
    }

    @Test
    void 每个执行态映射与契约逐条一致() throws Exception {
        Map<String, Row> rows = parseProjectionMapping();
        for (ExecutionStatus s : ExecutionStatus.values()) {
            Row row = rows.get(s.name());
            ProjectionTarget target = ProjectionMapping.map(s);
            assertEquals(row.task(), target.taskStatus().name(), "task 映射不一致: " + s);
            assertEquals(row.run(), target.runStatus().name(), "run 映射不一致: " + s);
        }
    }

    @Test
    void SUCCESS映射为SUCCEEDED而非SUCCESS() {
        ProjectionTarget target = ProjectionMapping.map(ExecutionStatus.SUCCESS);
        assertEquals(TaskStatus.SUCCEEDED, target.taskStatus());
        assertEquals(RunStatus.SUCCEEDED, target.runStatus());
    }

    @Test
    void UNKNOWN不得折叠为FAILED并需核验() {
        ProjectionTarget target = ProjectionMapping.map(ExecutionStatus.UNKNOWN);
        assertEquals(RunStatus.WAITING, target.runStatus());
        assertEquals(TaskStatus.WAITING, target.taskStatus());
        assertTrue(target.reconciliationRequired());
        assertEquals("RECONCILIATION", target.waitingReason());
        assertFalse(target.runStatus() == RunStatus.FAILED);
    }

    @Test
    void WAITING_APPROVAL折叠为WAITING且带原因() {
        ProjectionTarget target = ProjectionMapping.map(ExecutionStatus.WAITING_APPROVAL);
        assertEquals(RunStatus.WAITING, target.runStatus());
        assertEquals("APPROVAL", target.waitingReason());
    }

    @Test
    void CANCEL_REQUESTED不得映射为CANCELED() {
        ProjectionTarget target = ProjectionMapping.map(ExecutionStatus.CANCEL_REQUESTED);
        assertEquals(RunStatus.CANCEL_REQUESTED, target.runStatus());
        assertFalse(target.runStatus().terminal());
    }

    @Test
    void 投影层枚举不含执行层SUCCESS() {
        for (RunStatus s : RunStatus.values()) {
            assertFalse("SUCCESS".equals(s.name()), "Run 投影层不得出现 SUCCESS");
        }
        for (TaskStatus s : TaskStatus.values()) {
            assertFalse("SUCCESS".equals(s.name()), "Task 投影层不得出现 SUCCESS");
        }
        assertTrue(RunStatus.valueOf("SUCCEEDED").terminal());
        assertTrue(TaskStatus.valueOf("SUCCEEDED").terminal());
    }
}