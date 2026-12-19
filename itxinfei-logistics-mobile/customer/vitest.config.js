import { defineConfig } from 'vitest/config'
import { fileURLToPath, URL } from 'node:url'

// 仅测试用配置：不复用 vite.config.js 里的 @dcloudio/vite-plugin-uni
// （uni 插件要求 vue/compiler-sfc，纯函数用例用不到），保留别名即可。
export default defineConfig({
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url)),
      '@shared': fileURLToPath(new URL('../shared', import.meta.url)),
    },
  },
  test: {
    environment: 'node',
    include: ['src/**/*.spec.{js,ts}'],
  },
})
