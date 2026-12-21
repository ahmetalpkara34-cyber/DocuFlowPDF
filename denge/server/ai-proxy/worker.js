/**
 * Optional free proxy (Cloudflare Workers free plan) so app users don't need their own Gemini key.
 * The key stays on the server: `npx wrangler secret put GEMINI_API_KEY`.
 * Only generateContent on Gemini models is forwarded.
 */
const ALLOWED = /^\/v1beta\/models\/gemini-[\w.-]+:generateContent$/;

export default {
  async fetch(request, env) {
    if (request.method === 'OPTIONS') return new Response(null, { headers: cors() });
    const url = new URL(request.url);
    if (request.method !== 'POST' || !ALLOWED.test(url.pathname)) return new Response('Not found', { status: 404, headers: cors() });
    const body = await request.text();
    if (body.length > 4_000_000) return new Response('Too large', { status: 413, headers: cors() });
    const upstream = await fetch(`https://generativelanguage.googleapis.com${url.pathname}`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'x-goog-api-key': env.GEMINI_API_KEY },
      body,
    });
    return new Response(upstream.body, { status: upstream.status, headers: { ...cors(), 'Content-Type': 'application/json' } });
  },
};

function cors() {
  return { 'Access-Control-Allow-Origin': '*', 'Access-Control-Allow-Methods': 'POST, OPTIONS', 'Access-Control-Allow-Headers': 'Content-Type' };
}
