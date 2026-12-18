import { fileURLToPath, URL } from 'node:url';
import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';
import tailwindcss from '@tailwindcss/vite';

/**
 * 开发代理：
 * - `/api/v1/ai/**` → Python 原型 API（8090，仅尚未迁移的五个原型页过渡使用）；
 * - 其余 `/api/v1/**`（`/auth/login`、`/auth/me`、`/tenants` …）→ **Java 公网网关**（8080）。
 *
 * ⚠️ 浏览器唯一入口是 Java 公网 API（API契约 §1）；Python 直连目标（8090）仅过渡。
 */
export default defineConfig({
  plugins: [react(), tailwindcss()],
  resolve: {
    alias: { '@': fileURLToPath(new URL('./src', import.meta.url)) },
  },
  server: {
    port: 5173,
    strictPort: true,
    proxy: {
      '/api/v1/ai': { target: 'http://127.0.0.1:8090', changeOrigin: false },
      '/api/v1': { target: 'http://127.0.0.1:8080', changeOrigin: false },
    },
  },
  build: { target: 'es2022', sourcemap: true },
});