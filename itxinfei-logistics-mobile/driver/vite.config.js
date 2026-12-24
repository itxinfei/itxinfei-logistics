import { defineConfig, loadEnv } from 'vite'
import uni from '@dcloudio/vite-plugin-uni'
import { fileURLToPath, URL } from 'node:url'
import { readFileSync } from 'node:fs'

const pkg = JSON.parse(readFileSync(fileURLToPath(new URL('./package.json', import.meta.url)), 'utf8'))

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
    // 版本号从 package.json 注入，避免在源码里直接 import JSON（Vite 8/rolldown
    // 对 Vue SFC 内联脚本引用的 JSON 模块导出解析不一致）。
    define: {
      __APP_VERSION__: JSON.stringify(pkg.version),
    },
    resolve: {
      alias: {
        '@': fileURLToPath(new URL('./src', import.meta.url)),
        '@shared': fileURLToPath(new URL('../shared', import.meta.url)),
      },
    },
    server: {
      proxy: {
        // H5 开发态：相对 /api 反代，避免跨域。与线上一致统一走网关 8760——
        // BFF 无 context-path、控制器为裸路径，直连 8162 会多带 /api/web-driver 前缀导致 404。
        '/prod-api/web-driver': {
          target: process.env.VITE_PROXY_TARGET || 'http://127.0.0.1:8760',
          changeOrigin: true,
          rewrite: (p) => p.replace(/^\/prod-api/, '/api'),
        },
        '/api/web-driver': {
          target: process.env.VITE_PROXY_TARGET || 'http://127.0.0.1:8760',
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
