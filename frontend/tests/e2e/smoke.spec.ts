import { expect, test } from '@playwright/test';

/**
 * 冒烟 E2E（与当前路由一致）：
 * 未登录访问受保护页 → 重定向到登录页；登录页渲染关键元素。
 *
 * ⚠️ 真实登录需 Java 网关（8080）+ platform_db，属集成环境；此处只验证前端路由守卫。
 */
test('未登录访问根路径重定向到登录页', async ({ page }) => {
  await page.goto('/');
  await expect(page).toHaveURL(/\/login$/);
  await expect(page.getByText('企业 AI 平台 · 登录')).toBeVisible();
  await expect(page.getByPlaceholder('username')).toBeVisible();
  await expect(page.getByPlaceholder('password')).toBeVisible();
});

test('未登录访问租户页被重定向到登录页', async ({ page }) => {
  await page.goto('/tenants');
  await expect(page).toHaveURL(/\/login$/);
  await expect(page.getByText('企业 AI 平台 · 登录')).toBeVisible();
});

test('登录按钮在空输入时禁用', async ({ page }) => {
  await page.goto('/login');
  await expect(page.getByRole('button', { name: /登\s*录/ })).toBeDisabled();
});