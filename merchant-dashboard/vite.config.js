import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

export default defineConfig({
  plugins: [react()],
  build: {
    rollupOptions: {
      // Keep the entry assets reachable whichever pod responds during a rollout.
      output: {
        inlineDynamicImports: true,
        entryFileNames: 'assets/dashboard.js',
        assetFileNames: 'assets/[name][extname]',
      },
    },
  },
  test: { environment: 'jsdom' },
});
