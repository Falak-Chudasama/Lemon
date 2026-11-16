import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

export default defineConfig({
  plugins: [react()],
  server: {
    port: 5080,
    allowedHosts: ['lemon.jam', '127.0.0.6', 'api.lemon.jam', 'localhost'],
    proxy: {
      '/api': 'http://127.0.0.6:10000',
    },
  },
})
