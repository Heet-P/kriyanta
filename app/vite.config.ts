/// <reference types="vitest/config" />
import type { IncomingMessage, ServerResponse } from 'node:http';
import react from '@vitejs/plugin-react';
import { type Plugin, defineConfig, loadEnv } from 'vite';
import { type AIEnv, handleAIRequest } from './api/_lib/gemini.ts';

/**
 * Serves /api/ai in `vite dev` and `vite preview` through the same handler as
 * the Vercel function, reading GEMINI_API_KEY / GEMINI_MODEL from app/.env.local.
 * No VITE_ prefix: the key stays on the server and never reaches the bundle.
 */
function aiApi(): Plugin {
  let env: AIEnv = {};
  const middleware = async (req: IncomingMessage, res: ServerResponse) => {
    const chunks: Buffer[] = [];
    for await (const chunk of req) chunks.push(chunk as Buffer);
    // If the browser gives up (client timeout), stop the Gemini call too.
    const abort = new AbortController();
    res.on('close', () => { if (!res.writableEnded) abort.abort(); });
    const out = await handleAIRequest(req.method ?? 'GET', Buffer.concat(chunks).toString('utf8'), env, abort.signal);
    if (res.destroyed) return;
    res.statusCode = out.status;
    res.setHeader('Content-Type', 'application/json');
    res.end(JSON.stringify(out.body));
  };
  return {
    name: 'kriyanta-ai-api',
    configResolved(config) {
      const file = loadEnv(config.mode, config.root, '');
      env = {
        GEMINI_API_KEY: file.GEMINI_API_KEY ?? process.env.GEMINI_API_KEY,
        GEMINI_MODEL: file.GEMINI_MODEL ?? process.env.GEMINI_MODEL,
      };
    },
    configureServer(server) {
      server.middlewares.use('/api/ai', (req, res) => void middleware(req, res));
    },
    configurePreviewServer(server) {
      server.middlewares.use('/api/ai', (req, res) => void middleware(req, res));
    },
  };
}

// https://vite.dev/config/
export default defineConfig({
  plugins: [react(), aiApi()],
  test: {
    environment: 'node',
    include: ['src/**/*.test.ts'],
  },
});
