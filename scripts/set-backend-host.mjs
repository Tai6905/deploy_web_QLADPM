import { readFile, writeFile } from 'node:fs/promises';
import { checkDeployment } from './check-deployment.mjs';

const input = process.argv[2];
if (!input) throw new Error('Usage: node scripts/set-backend-host.mjs https://YOUR-SERVICE.onrender.com');
const backend = new URL(input);
if (backend.protocol !== 'https:' || backend.username || backend.password || backend.search || backend.hash || backend.pathname !== '/') {
  throw new Error('Provide the HTTPS backend origin without credentials, a path, query or fragment.');
}
try {
  await checkDeployment(backend.origin, { direct: true, timeout: 45000 });
} catch (error) {
  throw new Error(`Backend is not ready: ${error.message}. Vercel configuration was not changed.`);
}
const path = new URL('../vercel.json', import.meta.url);
const config = JSON.parse(await readFile(path, 'utf8'));
const rewrite = config.rewrites.find(item => item.source === '/backend/:path*');
if (!rewrite) throw new Error('Missing /backend proxy rewrite.');
rewrite.destination = `${backend.origin}/:path*`;
config.build ??= {};
config.build.env ??= {};
config.build.env.VITE_API_BASE_URL = '/backend';
config.build.env.VITE_CHAT_WS_URL = `wss://${backend.host}/ws/support`;
await writeFile(path, JSON.stringify(config, null, 2) + '\n');
console.log(`Configured REST /backend -> ${backend.origin} and chat -> ${config.build.env.VITE_CHAT_WS_URL}`);
