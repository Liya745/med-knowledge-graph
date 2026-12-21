import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

const proxy = { '/portal': 'http://localhost:8080' }
export default defineConfig(({ mode }) => ({
  // 用户端部署在 /medkg/ 子路径下，生产构建需要同步调整资源前缀
  base: mode === 'production' ? '/medkg/' : '/',
  plugins: [vue()],
  server: { port: 5173, proxy },
  preview: { proxy }
}))
