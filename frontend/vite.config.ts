/// <reference types="vitest/config" />
import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// The dev server passes /api to Spring Boot, so the browser sees one origin: no CORS, and the
// session and CSRF cookies work exactly as they will when Spring Boot serves the built files.
export default defineConfig({
  plugins: [react()],
  server: {
    host: '127.0.0.1',
    port: 5173,
    strictPort: true,
    proxy: {
      '/api': { target: 'http://127.0.0.1:8080' },
    },
  },
  build: {
    // Never put small files into the CSS as data: addresses. The Content-Security-Policy would block such fonts.
    assetsInlineLimit: 0,
  },
  test: {
    environment: 'jsdom',
  },
});
