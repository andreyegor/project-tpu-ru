import assert from 'node:assert/strict'
import { once } from 'node:events'
import http from 'node:http'
import https from 'node:https'

const host = 'devproject.red.tpu.ru'
const idp = 'auth.' + host
const loopback = '127.0.0.1'
const panelGroups = ['tpu-dev-admins', 'tpu-dev-developers']
const appCookies = ['accessToken=sample', 'refreshToken=sample']
const gateway = '__Secure-tpu_dev=gateway'
let calls, authStatus, group, requests = 0

// Заглушки в сетевом пространстве Nginx. Запросы теста выполняются последовательно.
for (const port of [4180, 8080, 8081, 8082, 8083, 9000]) {
  const server = http.createServer(async (req, res) => {
    let body = ''
    for await (const chunk of req) body += chunk
    calls.push({ port, path: req.url, method: req.method, headers: req.headers, body })
    if (port === 4180 && req.url.startsWith('/oauth2/auth')) {
      const allowed = new URL(req.url, 'http://localhost').searchParams.get('allowed_groups')
      res.statusCode = allowed && !allowed.split(',').includes(group) ? 403 : authStatus
    }
    if (port === 8080) res.setHeader('Set-Cookie', [
      'accessToken=sample; Path=/dev/api; Secure', 'refreshToken=sample; Path=/dev/api/auth; Secure'
    ])
    res.end('service-' + port)
  })
  server.listen(port, loopback)
  await once(server, 'listening')
}

async function check(domain, path, auth, expected, options = {}) {
  authStatus = auth
  group = options.group
  calls = []
  requests++
  const origin = 'https://' + domain
  const label = domain + path + ' auth=' + auth
  const headers = {
    host: domain, origin, 'X-Auth-Request-Groups': 'client', 'X-Forwarded-User': 'client',
    ...options.headers,
    cookie: options.cookie ?? [appCookies[0], gateway, appCookies[1]].join('; ')
  }
  const req = https.request({
    hostname: loopback, localAddress: options.source ?? loopback, servername: domain,
    ca: process.env.TEST_CA, agent: false, headers, path, method: options.body ? 'POST' : 'GET'
  })
  req.setTimeout(5000, () => req.destroy(new Error(label)))
  req.end(options.body)
  const [res] = await once(req, 'response')
  let body = ''
  for await (const chunk of res) body += chunk
  assert.equal(res.statusCode, expected, label)
  for (const call of calls) {
    assert.notEqual(call.headers['x-forwarded-user'], 'client', label)
    assert.notEqual(call.headers['x-auth-request-groups'], 'client', label)
    if (call.port !== 4180) assert.ok(!call.headers.cookie?.includes('gateway'), label)
  }
  if (expected !== 200) assert.ok(calls.every(c => c.port === 4180), label)
  if (expected === 302) assert.equal(res.headers.location, origin + '/oauth2/start')
  if (expected === 401) assert.equal(JSON.parse(body).error, 'authentication_required')
  if (options.content) assert.equal(body, options.content, label)
  return res
}

for (const domain of [host, 'adm.' + host]) {
  const app = domain === host ? 'frontend' : 'admin'
  const routes = {
    '/': 'index-' + app, '/projects/1': 'index-' + app, '/assets/test.js': 'asset-' + app,
    '/api/sprints/current': 'service-8080', '/api/files/test.png': 'service-8080'
  }
  const docs = { '/docs/': 'service-8082', '/docs/configuration.json': 'service-8082', '/docs-file/openapi.yaml': 'openapi: test' }
  if (domain === host) Object.assign(routes, docs)
  for (const [path, content] of Object.entries(routes)) {
    await check(domain, path, 401, path.startsWith('/api/') ? 401 : 302)
    await check(domain, path, 403, 403)
    await check(domain, path, 500, 500)
    await check(domain, path, 202, 200, { content })
    assert.equal(calls[0].path, '/oauth2/auth')
    if (path.startsWith('/docs/')) assert.equal(calls.at(-1).path, path.slice(5))
  }

  const body = 'a'.repeat(2 * 1024 * 1024)
  const res = await check(domain, '/api/files/upload', 202, 200, { body })
  const [auth, api] = calls
  assert.ok(!auth.body, 'auth_request must not receive the upload')
  assert.ok(auth.headers.cookie.includes(gateway))
  assert.equal(api.method, 'POST')
  assert.equal(api.path, '/api/files/upload')
  assert.equal(api.headers.origin, 'https://' + domain)
  assert.ok(api.body === body)
  assert.deepEqual(api.headers.cookie.split(/; */), appCookies)
  assert.deepEqual(res.headers['set-cookie'], [
    'accessToken=sample; Path=/api; Secure', 'refreshToken=sample; Path=/api/auth; Secure'
  ])
  await check(domain, '/api/auth/status', 202, 200, { cookie: '__Secure-tpu_dev_0=gateway; __Secure-tpu_dev_1=gateway' })
  await check(domain, '/oauth2/start', 401, 200, { content: 'service-4180' })
  await check(domain, '/oauth2/start?rd=/elsewhere', 401, 400)
  const hidden = ['/_auth', '/_auth_panels', '/oauth2/auth', '/healthz']
  if (domain !== host) hidden.push('/oauth2/callback', '/logs/', '/database/', ...Object.keys(docs))
  for (const path of hidden) {
    await check(domain, path, 202, 404)
    assert.equal(calls.length, 0)
  }
}
await check(host, '/oauth2/callback', 401, 200, { content: 'service-4180' })
for (const [base, port] of [['/logs/', 8083], ['/database/', 8081]]) {
  const path = base + 'api/test?allowed_groups=tpu-dev-analysts'
  await check(host, path, 202, 403, { group: 'tpu-dev-analysts' })
  await check(host, path, 202, 403, { group: panelGroups[0], source: '127.0.0.2' })
  for (const group of panelGroups) {
    await check(host, path, 202, 200, { group, content: 'service-' + port })
    assert.equal(calls[0].path, '/oauth2/auth?allowed_groups=' + panelGroups.join(','))
    assert.equal(calls[1].path, path)
  }
}
// У брокера свой вход. Проверка сессии OAuth2 Proxy здесь создала бы цикл.
const session = 'authentik_session=sample'
const csrf = 'authentik_csrf=sample'
const cookie = [session, gateway, '__Secure-tpu_dev_csrf=gateway', csrf].join('; ')
for (const path of ['/', '/application/o/authorize/?client_id=sample', '/if/admin/', '/if/flow/initial-setup/']) {
  await check(idp, path, 401, 200, { cookie, content: 'service-9000' })
  assert.equal(calls.length, 1)
  assert.equal(calls[0].path, path)
  assert.equal(calls[0].headers.host, idp)
  assert.equal(calls[0].headers['x-forwarded-proto'], 'https')
  assert.deepEqual(calls[0].headers.cookie.split(/; */), [session, csrf])
}
for (const path of ['/if/admin/', '/if/admin/users/', '/if/flow/initial-setup/']) {
  await check(idp, path, 202, 403, { source: '127.0.0.2' })
  assert.equal(calls.length, 0)
}
const headers = { authorization: 'Basic sample', 'content-type': 'application/x-www-form-urlencoded' }
await check(idp, '/application/o/token/', 401, 200, { headers, body: 'code=sample', content: 'service-9000' })
assert.equal(calls.length, 1)
assert.equal(calls[0].headers.authorization, headers.authorization)
assert.equal(calls[0].headers['content-type'], headers['content-type'])
assert.equal(calls[0].method, 'POST')
assert.equal(calls[0].body, 'code=sample')
console.log('Nginx integration checks passed for', requests, 'HTTPS requests')
process.exit(0)
