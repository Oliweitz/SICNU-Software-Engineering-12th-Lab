import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

// 开发期代理目标：默认直连单体 8080；
// 设置 API_PROXY_TARGET=http://localhost:8089 可让前端只访问网关（微服务拆分阶段 3）
const apiTarget = process.env.API_PROXY_TARGET || 'http://localhost:8080'
const wsTarget = process.env.WS_PROXY_TARGET || apiTarget.replace(/^http/, 'ws')

export default defineConfig({
  plugins: [vue()],
  server: {
    port: 5173,
    proxy: {
      // 开发期把 /api 代理到后端，避免跨域并让 CAS 跳转保持同源
      '/api': {
        target: apiTarget,
        changeOrigin: true,
      },
      // 开发期 WebSocket 同源代理（前端默认使用 location.host，与生产 Nginx 行为一致）
      '/ws': {
        target: wsTarget,
        ws: true,
        changeOrigin: true,
      },
    },
  },
})
