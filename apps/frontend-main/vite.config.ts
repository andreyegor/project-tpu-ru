/// <reference types="vitest/config" />
import { defineConfig } from 'vite'
import fs from 'fs'
import path from 'path'
import react from '@vitejs/plugin-react'
import svgr from 'vite-plugin-svgr'
import tsconfigPaths from 'vite-tsconfig-paths'

export default defineConfig({
  test: {
    maxWorkers: 4,
    env: {
      VITE_API_BASE_URL: '/dev/api',
      VITE_API_PROJECTS_URL: '/projects',
      VITE_API_PROJECTS_REVIEW_URL: '/review',
      VITE_OAUTH_AUTHORIZE_URL: 'https://oauth.example.org/authorize'
    },
    coverage: {
      provider: 'v8',
      thresholds: { lines: 90, statements: 85, branches: 77, functions: 80 },
      include: ['src/**/*.{ts,tsx}', '../../packages/{api-client,ui}/src/**/*.{ts,tsx}'],
      exclude: ['**/packages/api-client/src/schema.ts', '**/packages/test-utils/**', '**/*.d.ts', '**/*.test.{ts,tsx}'],
      excludeAfterRemap: true,
      allowExternal: true,
      reporter: ['text-summary', 'html', 'json-summary', 'json']
    }
  },
  plugins: [
    react({
      babel: {
        plugins: [['babel-plugin-react-compiler']]
      }
    }),
    tsconfigPaths(),
    svgr()
  ],
  resolve: {
    alias: {
      '@': path.resolve(__dirname, './src')
    }
  },
  server: (() => {
    const certDir = path.resolve(__dirname, 'certs')
    const keyPath = path.join(certDir, 'dev.key')
    const certPath = path.join(certDir, 'dev.crt')

    const hasCerts = fs.existsSync(keyPath) && fs.existsSync(certPath)

    return {
      host: true,
      proxy: {
        '/dev/api': {
          target: 'https://tpu.community.design',
          changeOrigin: true,
          cookieDomainRewrite: '',
          cookiePathRewrite: '/',
          configure: (proxy) => {
            proxy.on('proxyReq', (_proxyReq, req) => {
              if (req.url && (req.url.includes('/auth') || req.url.includes('/users/me'))) {
                console.log(`[ProxyReq] ${req.method} ${req.url} | Cookie: ${req.headers['cookie'] || '(none)'}`);
              }
            });
            proxy.on('proxyRes', (proxyRes, req) => {
              if (req.url && req.url.includes('/auth')) {
                console.log(`[ProxyRes] ${req.method} ${req.url} -> ${proxyRes.statusCode} | Set-Cookie:`, proxyRes.headers['set-cookie'] || '(none)');
              }
            });
          }
        }
      },
      ...(hasCerts && {
        https: {
          key: fs.readFileSync(keyPath),
          cert: fs.readFileSync(certPath)
        }
      })
    }
  })()
})
