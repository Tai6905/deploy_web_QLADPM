// Read-only deployment check: no credentials, cookies, or database writes.
const site = (process.argv[2] || 'https://deploy-web-qladpm.vercel.app').replace(/\/$/, '');
const required = ['/api/chat/rooms', '/api/chat/rooms/{id}/messages'];
async function json(path) {
  const response = await fetch(`${site}/backend${path}`, { signal: AbortSignal.timeout(20000), headers: { Accept: 'application/json' }, cache: 'no-store' });
  if (!response.ok) throw new Error(`${path}: HTTP ${response.status}`);
  if (!response.headers.get('content-type')?.includes('application/json')) throw new Error(`${path}: expected JSON; check the Vercel proxy.`);
  return response.json();
}
try {
  const [session, specification] = await Promise.all([json('/api/auth/session'), json('/v3/api-docs')]);
  if (session.authenticated !== false) throw new Error('Unexpected public session response.');
  for (const path of required) {
    for (const method of ['get', 'post']) {
      if (!specification.paths?.[path]?.[method]) throw new Error(`Backend is missing ${method.toUpperCase()} ${path}. Deploy the latest backend commit on Railway.`);
    }
  }
  const response = await fetch(`${site}/backend/api/chat/rooms`, { signal: AbortSignal.timeout(20000), cache: 'no-store' });
  if (response.status !== 401) throw new Error(`Unauthenticated Chat must return 401, received ${response.status}.`);
  console.log('PASS: Vercel proxy, session, Chat API routes and authentication guard.');
} catch (error) {
  console.error(`FAIL: ${error.message}`);
  process.exitCode = 1;
}
