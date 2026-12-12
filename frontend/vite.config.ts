import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import tailwindcss from '@tailwindcss/vite'
import { fileURLToPath, URL } from 'node:url'

// 后端地址。默认值给本地常驻的 8787，但实际端口常变
// （容器映射、临时实例、验证脚本），所以允许用环境变量覆盖，
// 省得每次改这一行再改回来。
const BACKEND = process.env.VITE_BACKEND ?? 'http://127.0.0.1:8787'

export default defineConfig({
  plugins: [react(), tailwindcss()],
  resolve: {
    alias: { '@': fileURLToPath(new URL('./src', import.meta.url)) },
  },
  server: {
    host: '127.0.0.1',
    port: 5273,
    strictPort: false,
    watch: {
      // 编辑器/工具写入时的临时目录会让 fs.watch 抛 EBUSY
      ignored: [
        '**/node_modules/**',
        '**/.git/**',
        '**/*.tmpdir/**',
        '**/.*.tmpdir/**',
        '**/*.tmp',
      ],
    },
    proxy: {
      '/api': BACKEND,
      '/media': BACKEND,
      '/covers': BACKEND,
    },
  },
})
