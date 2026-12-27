import { describe, expect, it } from 'vitest';
import { handleApiRequest, isValidModelId } from '../../worker/index';

describe('Cloudflare Worker proxy', () => {
  describe('isValidModelId', () => {
    it('accepts valid Gemini model identifiers', () => {
      expect(isValidModelId('gemini-flash-latest')).toBe(true);
      expect(isValidModelId('gemini-2.5-pro')).toBe(true);
      expect(isValidModelId('gemini-2.0-flash-exp')).toBe(true);
      expect(isValidModelId('gemini_2.5_flash_preview')).toBe(true);
    });

    it('rejects empty strings, spaces, path traversal, and overly long identifiers', () => {
      expect(isValidModelId('')).toBe(false);
      expect(isValidModelId('gemini 2.5 pro')).toBe(false);
      expect(isValidModelId('../models/secret')).toBe(false);
      expect(isValidModelId('gemini/../../evil')).toBe(false);
      expect(isValidModelId('..')).toBe(false);
      expect(isValidModelId('gemini-flash?key=123')).toBe(false);
      expect(isValidModelId('a'.repeat(121))).toBe(false);
    });
  });

  describe('handleApiRequest', () => {
    it('returns 200 ok on GET /api/health', async () => {
      const req = new Request('https://subooli.example/api/health', { method: 'GET' });
      const res = await handleApiRequest(req);
      expect(res.status).toBe(200);
      const body = (await res.json()) as { ok: boolean; service: string };
      expect(body).toEqual({ ok: true, service: 'subooli' });
    });

    it('returns 204 CORS headers on OPTIONS /api/transcribe', async () => {
      const req = new Request('https://subooli.example/api/transcribe', {
        method: 'OPTIONS',
      });
      const res = await handleApiRequest(req);
      expect(res.status).toBe(204);
      expect(res.headers.get('Access-Control-Allow-Origin')).toBe('*');
    });

    it('returns 400 when x-gemini-api-key header is missing', async () => {
      const modelsReq = new Request('https://subooli.example/api/models', {
        method: 'GET',
      });
      const modelsRes = await handleApiRequest(modelsReq);
      expect(modelsRes.status).toBe(400);

      const testKeyReq = new Request('https://subooli.example/api/test-key', {
        method: 'POST',
      });
      const testKeyRes = await handleApiRequest(testKeyReq);
      expect(testKeyRes.status).toBe(400);

      const transcribeReq = new Request('https://subooli.example/api/transcribe', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ model: 'gemini-flash-latest', contents: [] }),
      });
      const transcribeRes = await handleApiRequest(transcribeReq);
      expect(transcribeRes.status).toBe(400);
    });

    it('returns 400 when POST /api/transcribe receives an invalid model id', async () => {
      const req = new Request('https://subooli.example/api/transcribe', {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          'x-gemini-api-key': 'AIzaFakeTestKey',
        },
        body: JSON.stringify({
          model: '../evil',
          contents: [{ role: 'user', parts: [{ text: 'hi' }] }],
        }),
      });
      const res = await handleApiRequest(req);
      expect(res.status).toBe(400);
    });
  });
});
