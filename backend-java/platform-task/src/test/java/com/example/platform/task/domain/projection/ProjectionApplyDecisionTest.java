package com.example.platform.task.domain.projection;

import com.example.platform.task.domain.projection.ProjectionApplyDecision.Current;
import com.example.platform.task.domain.projection.ProjectionApplyDecision.Decision;
import com.example.platform.task.domain.projection.ProjectionApplyDecision.Incoming;
import com.example.platform.task.domain.projection.ProjectionApplyDecision.Outcome;
import com.example.platform.task.domain.runtime.RunStatus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 投影判定单测（CONTRACT-008 §8.4/§8.5/§7.6；DEC-API-003）。
 */
class ProjectionApplyDecisionTest {

    private static Incoming incoming(long seq, RunStatus status) {
        return new Incoming(seq, "evt-" + seq, status, null, null, false, 1L, null);
    }

    @Test
    void 序号连续正常推进() {
        Decision d = ProjectionApplyDecision.decide(
                new Current("QUEUED", 1L, null), incoming(2, RunStatus.RUNNING));
        assertEquals(Outcome.APPLIED, d.outcome());
        assertNull(d.pendingGapSequence());
        assertFalse(d.reconciliationRequired());
    }

    @Test
    void 重复或旧事件不覆盖() {
        Decision d = ProjectionApplyDecision.decide(
                new Current("RUNNING", 5L, null), incoming(5, RunStatus.FAILED));
        assertEquals(Outcome.STALE_IGNORED, d.outcome());
        Decision older = ProjectionApplyDecision.decide(
                new Current("RUNNING", 5L, null), incoming(3, RunStatus.RUNNING));
        assertEquals(Outcome.STALE_IGNORED, older.outcome());
    }

    @Test
    void 序号缺口暂缓并标核验不推进序号() {
        Decision d = ProjectionApplyDecision.decide(
                new Current("RUNNING", 2L, null), incoming(5, RunStatus.SUCCEEDED));
        assertEquals(Outcome.GAP_DEFERRED, d.outcome());
        assertEquals(5L, d.pendingGapSequence());
        assertTrue(d.reconciliationRequired());
        assertEquals("EVENT_SEQUENCE_GAP", d.reconciliationReason());
    }

    @Test
    void 缺口补齐后待补序号清空且可正常推进() {
        Decision gap = ProjectionApplyDecision.decide(
                new Current("RUNNING", 2L, null), incoming(4, RunStatus.SUCCEEDED));
        assertEquals(4L, gap.pendingGapSequence());
        // 补齐到 4 后（lastSeq=4）再推进到 5：正常
        Decision d = ProjectionApplyDecision.decide(
                new Current("RUNNING", 4L, null), incoming(5, RunStatus.SUCCEEDED));
        assertEquals(Outcome.APPLIED, d.outcome());
        assertNull(d.pendingGapSequence());
    }

    @Test
    void 终态保护成功不被旧不同状态覆盖() {
        Decision d = ProjectionApplyDecision.decide(
                new Current("SUCCEEDED", 4L, null), incoming(5, RunStatus.FAILED));
        assertEquals(Outcome.TERMINAL_IGNORED, d.outcome());
    }

    @Test
    void 终态保护同状态幂等可接受() {
        Decision d = ProjectionApplyDecision.decide(
                new Current("SUCCEEDED", 4L, null), incoming(5, RunStatus.SUCCEEDED));
        assertEquals(Outcome.APPLIED, d.outcome());
    }

    @Test
    void CANCEL_REQUESTED非终态可继续推进() {
        Decision d = ProjectionApplyDecision.decide(
                new Current("CANCEL_REQUESTED", 4L, null), incoming(5, RunStatus.CANCELED));
        assertEquals(Outcome.APPLIED, d.outcome());
    }

    @Test
    void UNKNOWN投影为WAITING带核验原因() {
        Incoming unknown = new Incoming(3, "evt-3", RunStatus.WAITING, "RECONCILIATION",
                "TOOL_RESULT_UNKNOWN", true, 1L, null);
        Decision d = ProjectionApplyDecision.decide(new Current("RUNNING", 2L, null), unknown);
        assertEquals(Outcome.APPLIED, d.outcome());
        assertEquals("RECONCILIATION", d.waitingReason());
        assertTrue(d.reconciliationRequired());
        assertEquals("TOOL_RESULT_UNKNOWN", d.reconciliationReason());
    }

    @Test
    void WAITING_APPROVAL投影为WAITING带审批原因() {
        Incoming approval = new Incoming(3, "evt-3", RunStatus.WAITING, "APPROVAL", null, false,
                1L, null);
        Decision d = ProjectionApplyDecision.decide(new Current("RUNNING", 2L, null), approval);
        assertEquals(Outcome.APPLIED, d.outcome());
        assertEquals("APPROVAL", d.waitingReason());
        assertFalse(d.reconciliationRequired());
    }

    @Test
    void 空投影默认序号0首次事件seq1正常推进() {
        Decision d = ProjectionApplyDecision.decide(
                new Current("ACCEPTED", null, null), incoming(1, RunStatus.RUNNING));
        assertEquals(Outcome.APPLIED, d.outcome());
    }
}