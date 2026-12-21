import { fileURLToPath, URL } from 'node:url';
import tailwindcss from '@tailwindcss/vite';
import react from '@vitejs/plugin-react';
import { defineConfig } from 'vite';

/**
 * Configuração do Vite (Web/PWA).
 *
 * Em desenvolvimento, `/api` é encaminhado ao backend Spring Boot para o
 * frontend usar a mesma origem (e o mesmo contrato de cookies/CSRF do
 * ambiente de produção). `/ws` precisa de `ws: true` para o upgrade do STOMP
 * do console do operador. Os cabeçalhos de segurança completos, incluindo a CSP,
 * ficam no Nginx (`nginx.conf`), que serve o build de produção.
 */
export default defineConfig({
  plugins: [react(), tailwindcss()],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url)),
    },
  },
  server: {
    port: 3000,
    strictPort: true,
    headers: {
      'X-Content-Type-Options': 'nosniff',
      'X-Frame-Options': 'DENY',
      'Referrer-Policy': 'strict-origin-when-cross-origin',
      'Permissions-Policy': 'geolocation=(self), camera=(), microphone=()',
    },
    proxy: {
        '/api': {
          target: process.env.VITE_PROXY_TARGET ?? 'http://localhost:8080',
          changeOrigin: true,
        },
        // Console do operador: STOMP sobre WebSocket, JWT no frame CONNECT.
      '/ws': {
        target: process.env.VITE_PROXY_TARGET ?? 'http://localhost:8080',
        changeOrigin: true,
        ws: true,
      },
    },
  },
  preview: {
    port: 3000,
  },
  build: {
    target: 'es2022',
    sourcemap: false,
    rollupOptions: {
      output: {
        manualChunks(id) {
          if (id.includes('node_modules/maplibre-gl') || id.includes('node_modules/pmtiles')) {
            return 'vendor-maplibre';
          }
          return undefined;
        },
      },
    },
  },
});
