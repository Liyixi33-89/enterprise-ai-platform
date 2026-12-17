// ESLint 扁平配置（AI-GOV-001 规则落地）
//
// 对应规则（.ai/rules/04-frontend.md）：
//   AI-RULE-ARCH-006  React 不得直接访问 Python 内部 API（/internal/v1）
//   AI-RULE-FE-005    不得将 Bearer Token 或 Provider Key 存入 localStorage
//   AI-RULE-FE-006    不得将 Token / Key 或敏感参数放入 URL
//   AI-RULE-SEC-022   Markdown/HTML 必须安全渲染（禁止 dangerouslySetInnerHTML）
//
// ⚠️ 本配置依赖既有 devDependencies（@eslint/js、typescript-eslint、globals、
//    eslint-plugin-react-hooks、eslint-plugin-react-refresh），未新增依赖。

import js from '@eslint/js'
import globals from 'globals'
import tseslint from 'typescript-eslint'
import reactHooks from 'eslint-plugin-react-hooks'
import reactRefresh from 'eslint-plugin-react-refresh'

const SECURITY_RULES = {
  'no-restricted-syntax': [
    'error',
    {
      selector: "Literal[value=/\\/internal\\/v1/]",
      message:
        'AI-RULE-ARCH-006: React 不得直接访问 Python 内部 API（/internal/v1）；只能经 Java Public API。',
    },
    {
      selector: "TemplateElement[value.raw=/\\/internal\\/v1/]",
      message:
        'AI-RULE-ARCH-006: React 不得直接访问 Python 内部 API（/internal/v1）；只能经 Java Public API。',
    },
    {
      selector:
        "MemberExpression[object.name='localStorage'][property.name='setItem']",
      message:
        'AI-RULE-FE-005: 不得将 Token / Provider Key 存入 localStorage；Bearer 只存内存。',
    },
    {
      selector:
        "MemberExpression[object.name='sessionStorage'][property.name='setItem']",
      message:
        'AI-RULE-FE-005: 不得将 Token / Provider Key 存入 sessionStorage；Bearer 只存内存。',
    },
    {
      selector: "JSXAttribute[name.name='dangerouslySetInnerHTML']",
      message:
        'AI-RULE-SEC-022: 不得使用 dangerouslySetInnerHTML；Markdown/HTML 必须安全渲染。',
    },
    {
      selector: "Literal[value=/[?&](token|access_token|api_key|apikey|key|password|secret)=/i]",
      message: 'AI-RULE-FE-006: 不得将 Token / Key 或敏感参数放入 URL。',
    },
  ],
}

export default tseslint.config(
  { ignores: ['dist', 'node_modules', 'coverage', 'playwright-report', 'test-results'] },
  js.configs.recommended,
  ...tseslint.configs.recommended,
  {
    files: ['src/**/*.{ts,tsx}'],
    languageOptions: {
      ecmaVersion: 2022,
      globals: { ...globals.browser, ...globals.es2021 },
    },
    plugins: {
      'react-hooks': reactHooks,
      'react-refresh': reactRefresh,
    },
    rules: {
      ...reactHooks.configs.recommended.rules,
      'react-refresh/only-export-components': ['warn', { allowConstantExport: true }],
      ...SECURITY_RULES,
    },
  },
  {
    files: ['tests/**/*.{ts,tsx}'],
    languageOptions: {
      ecmaVersion: 2022,
      globals: { ...globals.node, ...globals.jest },
    },
    rules: {
      ...SECURITY_RULES,
    },
  },
  {
    files: ['*.config.{js,ts}', 'vite.config.ts', 'vitest.config.ts', 'playwright.config.ts'],
    languageOptions: {
      globals: { ...globals.node },
    },
  },
)