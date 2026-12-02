// Read-only deployment check: no credentials, cookies, or database writes.
const site = (process.argv[2] || 'https://deploy-web-qladpm.vercel.app').replace(/\/$/, '');
const required = {
  '/api/chat/rooms': ['get', 'post'], '/api/chat/rooms/{roomId}/socket-ticket': ['post'], '/api/chat/rooms/{id}/messages': ['get', 'post'],
  '/admin/customers': ['get'], '/api/account/tracking-orders': ['get'],
  '/api/tracking/orders': ['get'], '/notifications': ['get'],
  '/search': ['get'], '/search/autocomplete': ['get'], '/products/filter': ['get'],
  '/users/{userId}/profile': ['get', 'patch'], '/users/{userId}/change-password': ['post'],
  '/return-requests': ['get', 'post'], '/admin/return-requests/{id}/review': ['patch'],
  '/conversations': ['get', 'post'], '/conversations/{id}/messages': ['get', 'post'],
  '/admin/analytics/top-products': ['get'],
};
async function json(path) {
  const response = await fetch(`${site}/backend${path}`, { signal: AbortSignal.timeout(20000), headers: { Accept: 'application/json' }, cache: 'no-store' });
  if (!response.ok) throw new Error(`${path}: HTTP ${response.status}`);
  if (!response.headers.get('content-type')?.includes('application/json')) throw new Error(`${path}: expected JSON; check the Vercel proxy.`);
  return response.json();
}
try {
  const [session, specification] = await Promise.all([json('/api/auth/session'), json('/v3/api-docs')]);
  if (session.authenticated !== false) throw new Error('Unexpected public session response.');
  for (const [path, methods] of Object.entries(required)) {
    for (const method of methods) {
      if (!specification.paths?.[path]?.[method]) throw new Error(`Backend is missing ${method.toUpperCase()} ${path}. Deploy the latest commit on the configured backend host.`);
    }
  }
  const response = await fetch(`${site}/backend/api/chat/rooms`, { signal: AbortSignal.timeout(20000), cache: 'no-store' });
  if (response.status !== 401) throw new Error(`Unauthenticated Chat must return 401, received ${response.status}.`);
  console.log('PASS: Vercel proxy/session, integrated backend API contracts and Chat authentication guard.');
} catch (error) {
  console.error(`FAIL: ${error.message}`);
  process.exitCode = 1;
}
