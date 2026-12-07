// Local read-only proxy to Lezrag, for recording its web page without typing the token into a browser.
// The token comes from the JV_TOKEN environment variable (read over SSH at launch, never printed)
// and is added to /api requests here, on the Mac. The browser only gets a dummy value.
// Only GET is forwarded: chat, commands, approvals and settings are refused, so nothing can change.
import http from 'node:http';

const UPSTREAM = { host: '192.168.100.53', port: 8080 };
const PORT = 8766;
const TOKEN = process.env.JV_TOKEN;
if (!TOKEN) { console.error('JV_TOKEN is not set'); process.exit(1); }

http.createServer((req, res) => {
  if (req.method !== 'GET' && req.method !== 'HEAD') {
    res.writeHead(403, { 'content-type': 'application/json' });
    return res.end(JSON.stringify({ detail: 'read-only recording proxy' }));
  }
  const headers = { ...req.headers, host: `${UPSTREAM.host}:${UPSTREAM.port}` };
  delete headers.authorization;
  if (req.url.startsWith('/api/')) headers.authorization = `Bearer ${TOKEN}`;
  const up = http.request({ ...UPSTREAM, path: req.url, method: req.method, headers }, (r) => {
    res.writeHead(r.statusCode, r.headers);
    r.pipe(res);
  });
  up.on('error', () => { res.writeHead(502); res.end(); });
  req.on('close', () => up.destroy());
  up.end();
}).listen(PORT, '127.0.0.1', () => console.log(`proxy ready on http://127.0.0.1:${PORT}`));
