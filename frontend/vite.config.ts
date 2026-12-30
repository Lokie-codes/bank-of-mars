import path from 'node:path';
import { defineConfig, loadEnv } from 'vite';
import react from '@vitejs/plugin-react';
import tailwindcss from '@tailwindcss/vite';

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '');
  const apiTarget = env.VITE_API_TARGET || 'http://127.0.0.1:8080';

  const apiProxy = {
    '/api': {
      target: apiTarget,
      changeOrigin: true,
      configure: (proxy: { on: (event: string, cb: (proxyReq: { removeHeader: (name: string) => void }) => void) => void }) => {
        proxy.on('proxyReq', (proxyReq) => {
          // Avoid Spring Security rejecting local Vite dev/preview Origin when BOM_CORS_ALLOWED_ORIGINS is empty
          proxyReq.removeHeader('origin');
        });
      },
    },
  };

  return {
    plugins: [react(), tailwindcss()],
    resolve: {
      alias: {
        '@': path.resolve(__dirname, 'src'),
      },
    },
    server: {
      port: 5173,
      proxy: apiProxy,
    },
    preview: {
      port: 4173,
      proxy: apiProxy,
    },
    build: {
      rollupOptions: {
        output: {
          manualChunks: {
            react: ['react', 'react-dom', 'react-router-dom'],
            query: ['@tanstack/react-query'],
          },
        },
      },
    },
    test: {
      globals: true,
      environment: 'jsdom',
      setupFiles: ['./src/test/setup.ts'],
      include: ['src/**/*.test.{ts,tsx}'],
      css: false,
    },
  };
});
