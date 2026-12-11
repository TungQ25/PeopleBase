import { defineConfig, loadEnv } from 'vite'
import react from '@vitejs/plugin-react'
import { fileURLToPath } from 'node:url'

// https://vite.dev/config/
export default defineConfig(({ mode }) => {
  // Share development ports without changing Vite's frontend-only envDir.
  // Root database/auth secrets are never added to the browser environment.
  const rootEnv = loadEnv(mode, fileURLToPath(new URL('..', import.meta.url)), '')
  return {
    plugins: [react()],
    server: {
      host: '127.0.0.1',
      port: Number(rootEnv.DEV_FRONTEND_PORT || 5173),
      strictPort: true,
      proxy: {
        '/api': { target: `http://localhost:${rootEnv.BACKEND_PORT || 8080}`, changeOrigin: true },
      },
    },
  }
})
