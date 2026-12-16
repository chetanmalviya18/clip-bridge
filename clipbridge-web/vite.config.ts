import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import tailwindcss from '@tailwindcss/vite'

export default defineConfig({
  plugins: [react(), tailwindcss()],
  server: {
    port: 5173,
    allowedHosts: true,
    proxy: {
      '/api/v1/auth': {
        target: 'http://localhost:8081',
        changeOrigin: true,
      },
      '/api/v1/devices': {
        target: 'http://localhost:8081',
        changeOrigin: true,
      },
      '/api/v1/clips/push': {
        target: 'http://localhost:8081',
        changeOrigin: true,
      },
      '/api/v1/clips/upload': {
        target: 'http://localhost:8081',
        changeOrigin: true,
      },
      '/api/v1/clips': {
        target: 'http://localhost:8082',
        changeOrigin: true,
      },
      '/ws-clip': {
        target: 'ws://localhost:8081',
        ws: true,
        changeOrigin: true,
      },
    },
  },
})
