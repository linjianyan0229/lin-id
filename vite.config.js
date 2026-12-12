import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
export default defineConfig({
  plugins: [vue()],
  server: {
    host: '127.0.0.1',
    port: Number(process.env.VITE_PORT || 5173),
    strictPort: true,
    fs: {
      deny: [
        '.env',
        '.env.*',
        '*.{crt,pem}',
        '**/.git/**',
        '**/.local/**',
        '**/server/**',
        '**/*.jwk',
        '**/*.jwk.next',
      ],
    },
    watch: { ignored: ['**/.local/**', '**/server/**', '**/playwright-report/**', '**/test-results/**'] },
    proxy: Object.fromEntries(
      ['/api', '/oauth2', '/.well-known', '/userinfo', '/connect', '/actuator'].map((path) => [
        path,
        { target: process.env.API_PROXY || 'http://127.0.0.1:8080', changeOrigin: false },
      ]),
    ),
  },
  build: {
    rollupOptions: {
      output: {
        manualChunks: {
          'element-plus': ['element-plus'],
          'vue-core': ['vue', 'vue-router', 'pinia', 'vue-i18n'],
          'http-client': ['axios'],
        },
      },
    },
  },
})
