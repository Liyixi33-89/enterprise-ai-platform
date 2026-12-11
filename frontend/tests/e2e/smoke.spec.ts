import { expect, test } from '@playwright/test';

test('运营后台渲染框架与菜单', async ({ page }) => {
  await page.goto('/admin/dashboard');
  await expect(page.getByText('电商运营后台')).toBeVisible();
  await expect(page.getByRole('heading', { name: '交易概览' })).toBeVisible();
  await expect(page.getByText('待裁决运行')).toBeVisible();
});

test('设计基线页展示已锁定版本', async ({ page }) => {
  await page.goto('/admin/system/design');
  await expect(page.getByRole('heading', { name: '设计基线与组件' })).toBeVisible();
  await expect(page.getByText('3.5.16 / 无 Spring AI')).toBeVisible();
});

test('订单页标注数据以 Java 服务为准', async ({ page }) => {
  await page.goto('/admin/orders');
  await expect(page.getByRole('heading', { name: '订单' })).toBeVisible();
  await expect(page.getByText('示例数据')).toBeVisible();
});