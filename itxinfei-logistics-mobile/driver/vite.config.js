import { defineConfig, loadEnv } from 'vite'
import uni from '@dcloudio/vite-plugin-uni'
import { fileURLToPath, URL } from 'node:url'

const DEMO_STUB = fileURLToPath(new URL('./src/demo/mock.stub.js', import.meta.url))

// 非演示构建把演示层换成空桩：真实产物里不留假数据与水印文案
function stripDemoLayer(mode) {
  return {
    name: 'strip-demo-layer',
    enforce: 'pre',
    resolveId(source) {
      if (mode === 'demo') return null
      if (/(^|[\/\\\\])demo[\/\\\\]mock\.js$/.test(source)) return DEMO_STUB
      return null
    },
  }
}

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '')
  return {
    // 演示构建用 .env.demo 的 VITE_BASE 部署到子路径；默认根路径
    base: env.VITE_BASE || '/',
    plugins: [stripDemoLayer(mode), uni()],
    resolve: {
      alias: {
        '@': fileURLToPath(new URL('./src', import.meta.url)),
        '@shared': fileURLToPath(new URL('../shared', import.meta.url)),
      },
    },
    server: {
      proxy: {
        // H5 开发态：相对 /api 反代到本地后端，避免跨域。
        // 本端 BFF 独立进程（monolith 单 jar 内同 FQN 控制器冲突会吞掉 BFF 侧），端口固定 8162。
        '/prod-api/web-driver': {
          target: 'http://127.0.0.1:8162',
          changeOrigin: true,
          rewrite: (p) => p.replace(/^\/prod-api/, '/api'),
        },
        '/api/web-driver': {
          target: 'http://127.0.0.1:8162',
          changeOrigin: true,
        },
        // config.ts 条件编译后 H5 走 /prod-api，开发态同样代理并改写前缀
        '/api': {
          target: process.env.VITE_PROXY_TARGET || 'http://127.0.0.1:8080',
          changeOrigin: true,
        },
        '/prod-api': {
          target: process.env.VITE_PROXY_TARGET || 'http://127.0.0.1:8080',
          changeOrigin: true,
          rewrite: (p) => p.replace(/^\/prod-api/, '/api'),
        },
      },
    },
  }
})
