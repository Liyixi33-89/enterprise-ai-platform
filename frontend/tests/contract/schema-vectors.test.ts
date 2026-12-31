import { describe, expect, it } from 'vitest';
import vectors from '@/api/generated/schema-vectors.json';
import { isValidAgainst, type JsonSchema } from '@/api/schema-validator';
import { ERROR_CODES, ERROR_CODE_META, RUN_STATUS } from '@/api/generated/contracts';

interface VectorCase {
  readonly id: string;
  readonly kind: 'positive' | 'negative';
  readonly description: string;
  readonly schemaRef: string;
  readonly expectValid: boolean;
  readonly expectError?: string | null;
  readonly instance: unknown;
}

interface VectorFile {
  readonly version: string;
  readonly schemas: Readonly<Record<string, JsonSchema>>;
  readonly cases: readonly VectorCase[];
}

const FILE = vectors as unknown as VectorFile;

/**
 * Schema 向量门禁（F0.1）：
 * 前端校验器必须与共享 fixtures 的双向判定一致（正向通过 / 负向被拒），
 * 否则说明前端校验器与契约真源漂移。
 */
describe('契约 Schema 向量（共享正负 fixtures）', () => {
  it('向量文件包含正向与负向用例', () => {
    // 与 Python 侧同口径：只向量化带内联 instance 的用例（当前 12 正向 + 6 负向可执行）
    expect(FILE.cases.length).toBeGreaterThanOrEqual(18);
    expect(FILE.cases.some((c) => c.kind === 'positive' && c.expectValid)).toBe(true);
    expect(FILE.cases.some((c) => c.kind === 'negative' && !c.expectValid)).toBe(true);
    expect(FILE.schemas['contracts/state/run-state.schema.json']).toBeDefined();
  });

  const positives = FILE.cases.filter((c) => c.expectValid);
  const negatives = FILE.cases.filter((c) => !c.expectValid);

  for (const vectorCase of positives) {
    it(`正向 ${vectorCase.id}：${vectorCase.description}`, () => {
      const schema = FILE.schemas[vectorCase.schemaRef];
      expect(schema, `缺少 schema ${vectorCase.schemaRef}`).toBeDefined();
      expect(isValidAgainst(schema as JsonSchema, vectorCase.instance)).toBe(true);
    });
  }

  for (const vectorCase of negatives) {
    it(`负向 ${vectorCase.id}：${vectorCase.description}`, () => {
      const schema = FILE.schemas[vectorCase.schemaRef];
      expect(schema, `缺少 schema ${vectorCase.schemaRef}`).toBeDefined();
      expect(isValidAgainst(schema as JsonSchema, vectorCase.instance)).toBe(false);
    });
  }
});

describe('生成类型与契约真源对齐', () => {
  it('错误码元数据覆盖所有 ERROR_CODES', () => {
    expect(ERROR_CODES.length).toBeGreaterThanOrEqual(128);
    for (const code of ERROR_CODES) {
      expect(ERROR_CODE_META[code], code).toBeDefined();
      // 202 = TOOL_RESULT_UNKNOWN（异步语义码，catalog 明确允许非 4xx）
      expect(ERROR_CODE_META[code].httpStatus).toBeGreaterThanOrEqual(200);
    }
    // catalog 明确：UNKNOWN 不得自动重发写操作 → retryable=false
    expect(ERROR_CODE_META.TOOL_RESULT_UNKNOWN.retryable).toBe(false);
  });

  it('Run 投影状态不含执行层 SUCCESS', () => {
    expect(RUN_STATUS).not.toContain('SUCCESS');
    expect(RUN_STATUS).toContain('SUCCEEDED');
  });
});