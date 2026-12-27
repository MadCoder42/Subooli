export interface WorkerEnv {
  ASSETS?: {
    fetch(request: Request): Promise<Response>;
  };
}

const GEMINI_API_BASE = 'https://generativelanguage.googleapis.com/v1beta';

const CORS_HEADERS: Record<string, string> = {
  'Access-Control-Allow-Origin': '*',
  'Access-Control-Allow-Methods': 'GET, POST, OPTIONS',
  'Access-Control-Allow-Headers': 'Content-Type, x-gemini-api-key',
  'Access-Control-Expose-Headers': 'Retry-After',
};

/**
 * Validates Gemini model identifier to prevent URL injection or path traversal.
 */
export function isValidModelId(model: string): boolean {
  if (typeof model !== 'string') return false;
  if (model.length === 0 || model.length > 120) return false;
  if (model.includes('..')) return false;
  return /^[a-zA-Z0-9._-]+$/.test(model);
}

function jsonResponse(
  body: unknown,
  status = 200,
  extraHeaders?: Record<string, string>,
): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      'Content-Type': 'application/json; charset=utf-8',
      'Cache-Control': 'no-store',
      ...CORS_HEADERS,
      ...(extraHeaders ?? {}),
    },
  });
}

function sanitizeErrorText(text: string, apiKey?: string): string {
  let clean = text;
  if (apiKey) {
    clean = clean.split(apiKey).join('[REDACTED]');
    clean = clean.split(encodeURIComponent(apiKey)).join('[REDACTED]');
  }
  return clean;
}

function extractRetryAfterHeader(upstream: Response): Record<string, string> {
  const retryAfter = upstream.headers.get('Retry-After');
  return retryAfter ? { 'Retry-After': retryAfter } : {};
}

function getApiKeyHeader(request: Request): string | null {
  const raw = request.headers.get('x-gemini-api-key');
  if (!raw) return null;
  const trimmed = raw.trim();
  return trimmed.length > 0 ? trimmed : null;
}

async function handleModelsRequest(request: Request): Promise<Response> {
  const apiKey = getApiKeyHeader(request);
  if (!apiKey) {
    return jsonResponse({ error: 'Missing x-gemini-api-key header' }, 400);
  }

  try {
    const upstreamUrl = `${GEMINI_API_BASE}/models?pageSize=200&key=${encodeURIComponent(apiKey)}`;
    const upstream = await fetch(upstreamUrl, {
      method: 'GET',
      headers: { Accept: 'application/json' },
    });

    const extraHeaders = extractRetryAfterHeader(upstream);
    const rawText = await upstream.text();

    try {
      const parsed = JSON.parse(rawText);
      return jsonResponse(parsed, upstream.status, extraHeaders);
    } catch {
      return jsonResponse(
        {
          error: sanitizeErrorText(
            rawText || upstream.statusText || 'Upstream returned non-JSON response',
            apiKey,
          ),
        },
        upstream.status,
        extraHeaders,
      );
    }
  } catch (err) {
    const message = err instanceof Error ? err.message : 'Failed to reach Gemini API';
    return jsonResponse({ error: sanitizeErrorText(message, apiKey) }, 502);
  }
}

async function handleTestKeyRequest(request: Request): Promise<Response> {
  const apiKey = getApiKeyHeader(request);
  if (!apiKey) {
    return jsonResponse(
      { ok: false, status: 400, latencyMs: 0, error: 'Missing x-gemini-api-key header' },
      400,
    );
  }

  const startedAt = Date.now();
  try {
    const upstreamUrl = `${GEMINI_API_BASE}/models?pageSize=1&key=${encodeURIComponent(apiKey)}`;
    const upstream = await fetch(upstreamUrl, {
      method: 'GET',
      headers: { Accept: 'application/json' },
    });
    const latencyMs = Math.max(0, Date.now() - startedAt);

    if (upstream.ok) {
      return jsonResponse({
        ok: true,
        status: upstream.status,
        latencyMs,
      });
    }

    let errorMessage = upstream.statusText || `HTTP ${upstream.status}`;
    try {
      const data = (await upstream.json()) as {
        error?: { message?: string } | string;
      };
      if (typeof data?.error === 'string') {
        errorMessage = data.error;
      } else if (data?.error?.message) {
        errorMessage = data.error.message;
      }
    } catch {
      // ignore body parse failure
    }

    return jsonResponse({
      ok: false,
      status: upstream.status,
      latencyMs,
      error: sanitizeErrorText(errorMessage, apiKey),
    });
  } catch (err) {
    const latencyMs = Math.max(0, Date.now() - startedAt);
    const message = err instanceof Error ? err.message : 'Network error';
    return jsonResponse({
      ok: false,
      status: 502,
      latencyMs,
      error: sanitizeErrorText(message, apiKey),
    });
  }
}

interface TranscribeRequestBody {
  model?: unknown;
  contents?: unknown;
  generationConfig?: unknown;
}

async function handleTranscribeRequest(request: Request): Promise<Response> {
  const apiKey = getApiKeyHeader(request);
  if (!apiKey) {
    return jsonResponse({ error: 'Missing x-gemini-api-key header' }, 400);
  }

  let payload: TranscribeRequestBody;
  try {
    payload = (await request.json()) as TranscribeRequestBody;
  } catch {
    return jsonResponse({ error: 'Invalid JSON request body' }, 400);
  }

  const model = typeof payload?.model === 'string' ? payload.model.trim() : '';
  if (!isValidModelId(model)) {
    return jsonResponse({ error: 'Invalid model identifier' }, 400);
  }

  if (!payload?.contents) {
    return jsonResponse({ error: 'Missing contents field in request body' }, 400);
  }

  try {
    const upstreamUrl = `${GEMINI_API_BASE}/models/${model}:generateContent?key=${encodeURIComponent(apiKey)}`;
    const upstreamBody: Record<string, unknown> = {
      contents: payload.contents,
    };
    if (payload.generationConfig !== undefined) {
      upstreamBody.generationConfig = payload.generationConfig;
    }

    const upstream = await fetch(upstreamUrl, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Accept: 'application/json',
      },
      body: JSON.stringify(upstreamBody),
    });

    const extraHeaders = extractRetryAfterHeader(upstream);
    const rawText = await upstream.text();

    try {
      const parsed = JSON.parse(rawText);
      return jsonResponse(parsed, upstream.status, extraHeaders);
    } catch {
      return jsonResponse(
        {
          error: sanitizeErrorText(
            rawText || upstream.statusText || 'Upstream returned non-JSON response',
            apiKey,
          ),
        },
        upstream.status,
        extraHeaders,
      );
    }
  } catch (err) {
    const message = err instanceof Error ? err.message : 'Failed to reach Gemini API';
    return jsonResponse({ error: sanitizeErrorText(message, apiKey) }, 502);
  }
}

export async function handleApiRequest(request: Request): Promise<Response> {
  const url = new URL(request.url);
  const method = request.method.toUpperCase();
  const pathname = url.pathname;

  if (method === 'OPTIONS') {
    return new Response(null, {
      status: 204,
      headers: CORS_HEADERS,
    });
  }

  if (pathname === '/api/health' && method === 'GET') {
    return jsonResponse({ ok: true, service: 'subooli' }, 200);
  }

  if (pathname === '/api/models' && method === 'GET') {
    return handleModelsRequest(request);
  }

  if (pathname === '/api/test-key' && method === 'POST') {
    return handleTestKeyRequest(request);
  }

  if (pathname === '/api/transcribe' && method === 'POST') {
    return handleTranscribeRequest(request);
  }

  return jsonResponse({ error: 'API route not found' }, 404);
}

export default {
  async fetch(request: Request, env: WorkerEnv): Promise<Response> {
    const url = new URL(request.url);
    if (url.pathname.startsWith('/api/')) {
      return handleApiRequest(request);
    }
    if (env && env.ASSETS) {
      return env.ASSETS.fetch(request);
    }
    return new Response('Not found', { status: 404 });
  },
};
