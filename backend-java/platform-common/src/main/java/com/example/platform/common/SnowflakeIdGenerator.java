package com.example.platform.common;

/**
 * Snowflake 风格 ID 生成器（41 位毫秒时间戳 + 10 位节点 + 12 位序列）。
 *
 * <p>纯 JDK 实现（无框架依赖），线程安全：同一毫秒内序列自增，溢出则等待下一毫秒；
 * 时钟回拨时使用上一次时间戳继续（避免重复 ID）。
 *
 * <p>布局（64 位正数）：
 * <pre>
 *   0 | 41 bits timestamp (ms since EPOCH) | 10 bits nodeId (0..1023) | 12 bits sequence (0..4095)
 * </pre>
 */
public final class SnowflakeIdGenerator implements IdGenerator {

    /** 自定义纪元：2024-01-01T00:00:00Z（毫秒）。 */
    private static final long EPOCH_MS = 1704067200000L;
    private static final int NODE_BITS = 10;
    private static final int SEQUENCE_BITS = 12;
    private static final long MAX_NODE = (1L << NODE_BITS) - 1;
    private static final long SEQUENCE_MASK = (1L << SEQUENCE_BITS) - 1;
    private static final int NODE_SHIFT = SEQUENCE_BITS;
    private static final int TIMESTAMP_SHIFT = SEQUENCE_BITS + NODE_BITS;

    private final long nodeId;
    private long lastTimestamp = -1L;
    private long sequence = 0L;

    public SnowflakeIdGenerator(long nodeId) {
        if (nodeId < 0 || nodeId > MAX_NODE) {
            throw new IllegalArgumentException("nodeId must be in [0, " + MAX_NODE + "]");
        }
        this.nodeId = nodeId;
    }

    @Override
    public synchronized long nextId() {
        long now = currentTimeMillis();
        if (now < lastTimestamp) {
            // 时钟回拨：沿用上一次时间戳，避免生成重复 ID。
            now = lastTimestamp;
        }
        if (now == lastTimestamp) {
            sequence = (sequence + 1) & SEQUENCE_MASK;
            if (sequence == 0) {
                now = waitNextMillis(lastTimestamp);
            }
        } else {
            sequence = 0L;
        }
        lastTimestamp = now;
        return ((now - EPOCH_MS) << TIMESTAMP_SHIFT) | (nodeId << NODE_SHIFT) | sequence;
    }

    private long waitNextMillis(long last) {
        long now = currentTimeMillis();
        while (now <= last) {
            now = currentTimeMillis();
        }
        return now;
    }

    /** 可被子类覆盖（测试固定时钟）。 */
    protected long currentTimeMillis() {
        return System.currentTimeMillis();
    }
}