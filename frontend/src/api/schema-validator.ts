/**
 * 契约 JSON Schema 子集校验器（F0.1 Schema 向量）。
 *
 * 目的：前端能对共享正负 fixtures 做与 Python jsonschema 同判的运行时校验，
 * 而不是拿生成的 TS 类型当校验（AI-RULE-FE-010：类型不做运行时校验）。
 *
 * 支持关键字（与 contracts/ 中 fixtures 目标 schema 实际使用面一致）：
 * type / required / properties / additionalProperties / enum / const / pattern /
 * minLength / maxLength / minimum / maximum / items / minItems / oneOf / anyOf /
 * allOf / not / if-then / $ref($defs) / format(date-time)。
 *
 * 未知关键字忽略（不抛错），但若出现未实现的关键字不影响结论——
 * 正负向向量是本校验器的对齐门禁，任何失配会在契约测试中暴露。
 */

export type JsonSchema = Readonly<Record<string, unknown>>;

const DATE_TIME = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d+)?(Z|[+-]\d{2}:\d{2})$/;

export interface ValidationIssue {
  readonly path: string;
  readonly keyword: string;
  readonly message: string;
}

export function validateSchema(schema: JsonSchema, instance: unknown): ValidationIssue[] {
  const issues: ValidationIssue[] = [];
  walk(schema, schema, instance, '', issues);
  return issues;
}

export function isValidAgainst(schema: JsonSchema, instance: unknown): boolean {
  return validateSchema(schema, instance).length === 0;
}

function resolveRef(root: JsonSchema, ref: string): JsonSchema | null {
  if (!ref.startsWith('#/')) {
    return null;
  }
  let node: unknown = root;
  for (const raw of ref.slice(2).split('/')) {
    const key = decodeURIComponent(raw).replace(/~1/g, '/').replace(/~0/g, '~');
    if (node === null || typeof node !== 'object') {
      return null;
    }
    node = (node as Record<string, unknown>)[key];
  }
  return node !== null && typeof node === 'object' ? (node as JsonSchema) : null;
}

function typeOf(value: unknown): string {
  if (value === null) {
    return 'null';
  }
  if (Array.isArray(value)) {
    return 'array';
  }
  if (typeof value === 'number') {
    return Number.isInteger(value) ? 'integer' : 'number';
  }
  return typeof value;
}

function matchesType(expected: string, value: unknown): boolean {
  if (expected === 'number') {
    return typeof value === 'number';
  }
  if (expected === 'integer') {
    return typeof value === 'number' && Number.isInteger(value);
  }
  return typeOf(value) === expected;
}

function walk(
  root: JsonSchema,
  schema: JsonSchema,
  instance: unknown,
  path: string,
  issues: ValidationIssue[],
): void {
  const ref = schema['$ref'];
  if (typeof ref === 'string') {
    const target = resolveRef(root, ref);
    if (target === null) {
      issues.push({ path, keyword: '$ref', message: `无法解析引用 ${ref}` });
      return;
    }
    walk(root, target, instance, path, issues);
  }

  const schemaType = schema['type'];
  if (typeof schemaType === 'string') {
    if (!matchesType(schemaType, instance)) {
      issues.push({ path, keyword: 'type', message: `期望 ${schemaType}，实际 ${typeOf(instance)}` });
      return;
    }
  } else if (Array.isArray(schemaType)) {
    if (!schemaType.some((t) => typeof t === 'string' && matchesType(t, instance))) {
      issues.push({ path, keyword: 'type', message: `期望 ${String(schemaType)}，实际 ${typeOf(instance)}` });
      return;
    }
  }

  if ('const' in schema && !deepEqual(schema['const'], instance)) {
    issues.push({ path, keyword: 'const', message: '不匹配 const 值' });
  }

  const enumValues = schema['enum'];
  if (Array.isArray(enumValues) && !enumValues.some((v) => deepEqual(v, instance))) {
    issues.push({ path, keyword: 'enum', message: '不在枚举允许值内' });
  }

  if (typeof instance === 'string') {
    checkString(schema, instance, path, issues);
  } else if (typeof instance === 'number') {
    checkNumber(schema, instance, path, issues);
  } else if (Array.isArray(instance)) {
    checkArray(root, schema, instance, path, issues);
  } else if (instance !== null && typeof instance === 'object') {
    checkObject(root, schema, instance as Record<string, unknown>, path, issues);
  }

  checkCombinators(root, schema, instance, path, issues);
}

function checkString(
  schema: JsonSchema,
  value: string,
  path: string,
  issues: ValidationIssue[],
): void {
  const minLength = schema['minLength'];
  if (typeof minLength === 'number' && value.length < minLength) {
    issues.push({ path, keyword: 'minLength', message: `长度 ${value.length} < ${minLength}` });
  }
  const maxLength = schema['maxLength'];
  if (typeof maxLength === 'number' && value.length > maxLength) {
    issues.push({ path, keyword: 'maxLength', message: `长度 ${value.length} > ${maxLength}` });
  }
  const pattern = schema['pattern'];
  if (typeof pattern === 'string' && !new RegExp(pattern, 'u').test(value)) {
    issues.push({ path, keyword: 'pattern', message: `不匹配 ${pattern}` });
  }
  if (schema['format'] === 'date-time' && !DATE_TIME.test(value)) {
    issues.push({ path, keyword: 'format', message: '非法 date-time' });
  }
}

function checkNumber(
  schema: JsonSchema,
  value: number,
  path: string,
  issues: ValidationIssue[],
): void {
  const minimum = schema['minimum'];
  if (typeof minimum === 'number' && value < minimum) {
    issues.push({ path, keyword: 'minimum', message: `${value} < ${minimum}` });
  }
  const maximum = schema['maximum'];
  if (typeof maximum === 'number' && value > maximum) {
    issues.push({ path, keyword: 'maximum', message: `${value} > ${maximum}` });
  }
}

function checkArray(
  root: JsonSchema,
  schema: JsonSchema,
  value: readonly unknown[],
  path: string,
  issues: ValidationIssue[],
): void {
  const minItems = schema['minItems'];
  if (typeof minItems === 'number' && value.length < minItems) {
    issues.push({ path, keyword: 'minItems', message: `元素数 ${value.length} < ${minItems}` });
  }
  const items = schema['items'];
  if (items !== null && typeof items === 'object' && !Array.isArray(items)) {
    value.forEach((item, index) => {
      walk(root, items as JsonSchema, item, `${path}/${index}`, issues);
    });
  }
}

function checkObject(
  root: JsonSchema,
  schema: JsonSchema,
  value: Record<string, unknown>,
  path: string,
  issues: ValidationIssue[],
): void {
  const required = schema['required'];
  if (Array.isArray(required)) {
    for (const key of required) {
      if (typeof key === 'string' && !(key in value)) {
        issues.push({ path: `${path}/${key}`, keyword: 'required', message: '缺少必填字段' });
      }
    }
  }

  const properties = (schema['properties'] ?? {}) as Record<string, unknown>;
  for (const [key, sub] of Object.entries(properties)) {
    if (key in value && sub !== null && typeof sub === 'object') {
      walk(root, sub as JsonSchema, value[key], `${path}/${key}`, issues);
    }
  }

  const additional = schema['additionalProperties'];
  if (additional === false) {
    for (const key of Object.keys(value)) {
      if (!(key in properties)) {
        issues.push({ path: `${path}/${key}`, keyword: 'additionalProperties', message: '不允许的额外字段' });
      }
    }
  } else if (additional !== null && typeof additional === 'object' && !Array.isArray(additional)) {
    for (const [key, item] of Object.entries(value)) {
      if (!(key in properties)) {
        walk(root, additional as JsonSchema, item, `${path}/${key}`, issues);
      }
    }
  }
}

function checkCombinators(
  root: JsonSchema,
  schema: JsonSchema,
  instance: unknown,
  path: string,
  issues: ValidationIssue[],
): void {
  const allOf = schema['allOf'];
  if (Array.isArray(allOf)) {
    for (const sub of allOf) {
      if (sub !== null && typeof sub === 'object') {
        walk(root, sub as JsonSchema, instance, path, issues);
      }
    }
  }

  const anyOf = schema['anyOf'];
  if (Array.isArray(anyOf)) {
    const ok = anyOf.some((sub) => sub !== null && typeof sub === 'object' && passes(root, sub as JsonSchema, instance));
    if (!ok) {
      issues.push({ path, keyword: 'anyOf', message: 'anyOf 无分支匹配' });
    }
  }

  const oneOf = schema['oneOf'];
  if (Array.isArray(oneOf)) {
    const passed = oneOf.filter(
      (sub) => sub !== null && typeof sub === 'object' && passes(root, sub as JsonSchema, instance),
    ).length;
    if (passed !== 1) {
      issues.push({ path, keyword: 'oneOf', message: `oneOf 匹配 ${passed} 个分支（应恰好 1 个）` });
    }
  }

  const not = schema['not'];
  if (not !== null && typeof not === 'object' && passes(root, not as JsonSchema, instance)) {
    issues.push({ path, keyword: 'not', message: '触发了 not 约束' });
  }

  const ifSchema = schema['if'];
  if (ifSchema !== null && typeof ifSchema === 'object' && passes(root, ifSchema as JsonSchema, instance)) {
    const thenSchema = schema['then'];
    if (thenSchema !== null && typeof thenSchema === 'object') {
      walk(root, thenSchema as JsonSchema, instance, path, issues);
    }
  } else {
    const elseSchema = schema['else'];
    if (elseSchema !== null && typeof elseSchema === 'object') {
      walk(root, elseSchema as JsonSchema, instance, path, issues);
    }
  }
}

function passes(root: JsonSchema, schema: JsonSchema, instance: unknown): boolean {
  const scratch: ValidationIssue[] = [];
  walk(root, schema, instance, '', scratch);
  return scratch.length === 0;
}

function deepEqual(a: unknown, b: unknown): boolean {
  if (a === b) {
    return true;
  }
  if (Array.isArray(a) && Array.isArray(b)) {
    return a.length === b.length && a.every((v, i) => deepEqual(v, b[i]));
  }
  if (a !== null && b !== null && typeof a === 'object' && typeof b === 'object') {
    const ak = Object.keys(a as Record<string, unknown>);
    const bk = Object.keys(b as Record<string, unknown>);
    if (ak.length !== bk.length) {
      return false;
    }
    return ak.every((k) =>
      deepEqual((a as Record<string, unknown>)[k], (b as Record<string, unknown>)[k]),
    );
  }
  return false;
}