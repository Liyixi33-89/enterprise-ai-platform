-- ======================================================================
-- platform_db / seeds / 01_dictionary.sql
-- L1 字典与枚举种子（DB-013 §5.3）
--
-- 依据：DB-013 §5.3「L1 字典/枚举必须 seed；L4 业务配置版本禁止 seed」
-- 幂等：全部 INSERT ... ON CONFLICT DO NOTHING
-- ======================================================================

-- ⚠️ 本文件当前**不含数据**。原因：
--   1. 动作码（Action Registry）真源是 AUTH-SPEC-001 §14 的 124 个动作基线，
--      需从该文档机械生成，不宜手工誊抄。
--   2. 状态枚举已由各表 CHECK 约束表达，无需再存字典表。
--
-- 待补（M1 阶段）：
--   - sys_permission 的动作码初始化（来源：AUTH-SPEC-001 §14）
--   - 默认租户策略模板（来源：PRD-01）
--   - 默认 SLI 模板（可用性/延迟/错误率，来源：PRD-12 OPS-REQ-118~120）

DO $$
BEGIN
    RAISE NOTICE 'platform_db seeds: dictionary placeholder (see file header)';
END $$;