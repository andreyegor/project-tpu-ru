import assert from 'node:assert/strict'
import { once } from 'node:events'
import http from 'node:http'
import https from 'node:https'

const host = 'devproject.red.tpu.ru'
const loopback = '127.0.0.1'
const external = '127.0.0.2'
const basic = ['app.access', 'admin.access', 'api.access', 'docs.access']
const developer = { source: external, grants: [...basic, 'logs.read', 'database.access', 'deploy.read'] }
const admin = { source: external, grants: [...developer.grants, 'deploy.execute', 'idp.manage'] }
const appCookies = ['accessToken=sample', 'refreshToken=sample']
const gateway = '__Secure-tpu_dev=gateway'
let calls, authStatus, grants, principal, requests = 0

// Заглушки в сетевом пространстве Nginx. Запросы теста выполняются последовательно.
for (const port of [4180, 8080, 8081, 8082, 8083, 8084, 9000, 9090, 9120]) {
  const server = http.createServer(async (req, res) => {
    let body = ''
    for await (const chunk of req) body += chunk
    calls.push({ port, path: req.url, method: req.method, headers: req.headers, body })
    if (port === 4180 && req.url.startsWith('/oauth2/auth')) {
      const allowed = new URL(req.url, 'http://localhost').searchParams.get('allowed_groups')
      res.statusCode = authStatus === 202 && (!allowed || !grants.includes(allowed)) ? 403 : authStatus
      if (res.statusCode === 202 && principal) res.setHeader('X-Auth-Request-Preferred-Username', principal)
    }
    if (port === 8084) {
      assert.equal(req.headers.cookie, undefined)
      if (req.url === '/docs-file/openapi.yaml') return res.end('openapi: test')
      return res.end((req.url.startsWith('/assets/') ? 'asset-' : 'index-') + (req.headers.host === host ? 'frontend' : 'admin'))
    }
    if (port === 8081) res.setHeader('Referrer-Policy', 'no-referrer')
    if (port === 9120) {
      res.setHeader('Access-Control-Allow-Origin', '*')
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
  grants = options.grants ?? basic
  principal = options.principal ?? '123'
  calls = []
  requests++
  const origin = 'https://' + domain
  const label = domain + path + ' auth=' + auth
  const headers = {
    host: domain, origin, 'X-Auth-Request-Groups': 'client', 'X-Forwarded-User': 'client',
    'X-TPU-User': '999', 'X-Auth-Request-Preferred-Username': '999', 'X-Panel-User': '999',
    'Remote-User': 'client', 'Remote-Roles': 'all', 'X-Remote-User': 'client', 'X-Forwarded-For': loopback,
    ...options.headers,
    cookie: options.cookie ?? [appCookies[0], gateway, appCookies[1]].join('; ')
  }
  const req = https.request({
    hostname: loopback, localAddress: options.source ?? loopback, servername: domain,
    ...(options.monitor && { cert: process.env.TEST_CERT, key: process.env.TEST_KEY }),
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
    assert.equal(call.headers['x-auth-request-preferred-username'], undefined, label)
    assert.equal(call.headers['x-tpu-user'], call.port === 8080 && principal ? principal : undefined, label)
    assert.equal(call.headers['remote-user'], call.port === 8083 ? principal : undefined, label)
    assert.equal(call.headers['remote-roles'], call.port === 8083 ? 'none' : undefined, label)
    assert.equal(call.headers['x-remote-user'], call.port === 9090 ? principal : undefined, label)
    if (call.port !== 4180) assert.ok(!call.headers.cookie?.includes('gateway'), label)
    if (call.port === 9120) assert.equal(res.headers['access-control-allow-origin'], undefined, label)
  }
  if (expected !== 200) assert.ok(calls.every(c => c.port === 4180), label)
  if (expected === 302) assert.equal(res.headers.location, options.location ?? origin + '/oauth2/start')
  if (expected === 401 && path.startsWith('/api/')) assert.equal(JSON.parse(body).error, 'authentication_required')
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
    const grant = path.startsWith('/docs') ? 'docs.access' : path.startsWith('/api/') ? 'api.access'
      : domain === host ? 'app.access' : 'admin.access'
    assert.equal(calls[0].path, '/oauth2/auth?allowed_groups=' + grant)
    await check(domain, path, 202, 403, { grants: basic.filter(g => g !== grant) })
    await check(domain, path, 202, 200, { grants: [grant] })
    if (path.startsWith('/docs/')) assert.equal(calls.at(-1).path, path.slice(5))
  }

  const monitor = { monitor: true, principal: '' }
  for (const path of ['/', '/api/sprints/current', '/api/projects?limit=1', '/api/projects?limit=1&q=project']) {
    await check(domain, path, 401, 200, monitor)
    assert.deepEqual(calls.map(c => c.port), [path === '/' ? 8084 : 8080])
    assert.equal(calls[0].headers.cookie, undefined)
  }
  for (const path of ['/deploy/', '/logs/', '/database/', '/api/projects?limit=2', '/api/auth/status']) {
    await check(domain, path, 202, 403, monitor)
    assert.equal(calls.length, 0)
  }
  await check(domain, '/api/sprints/current', 202, 403, { ...monitor, body: 'forbidden' })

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
  assert.equal(calls.at(-1).headers.cookie, undefined)
  await check(domain, '/api/auth/status', 202, 200, { principal: '', content: 'service-8080' })
  await check(domain, '/api/auth/logout', 202, 200, {
    body: 'logout', headers: { origin: 'https://' + (domain === host ? 'adm.' + host : host) },
    principal: '456', content: 'service-8080'
  })
  await check(domain, '/api/auth/logout', 202, 403, { body: 'logout', headers: { origin: 'https://other.invalid' } })
  await check(domain, '/oauth2/start', 401, 200, { content: 'service-4180' })
  await check(domain, '/oauth2/start?rd=/elsewhere', 401, 400)
  const hidden = ['/_auth', '/_auth_panels', '/_auth_admin', '/_panel_start', '/_sso_logout', '/_deploy_ui',
    '/_deploy_file/assets/test.js', '/oauth2/auth', '/healthz', '/komodo', '/komodo/', '/komodo/user']
  if (domain !== host) hidden.push('/oauth2/callback', '/logs/', '/database/', '/idp/', '/deploy/', ...Object.keys(docs))
  for (const path of hidden) {
    await check(domain, path, 202, 404)
    assert.equal(calls.length, 0)
  }
}
await check(host, '/oauth2/callback', 401, 200, { content: 'service-4180' })
const clear = await check('adm.' + host, '/oauth2/clear', 401, 302, { location: 'https://' + host + '/oauth2/sign_out' })
assert.equal(clear.headers['set-cookie'].filter(value => value.includes('Max-Age=0')).length, 2)
await check('adm.' + host, '/oauth2/clear?rd=/elsewhere', 401, 400)
for (const [path, grant] of [
  ['/logs/api/test', 'logs.read'], ['/database/browser/', 'database.access'],
  ['/deploy/', 'deploy.read'], ['/deploy/execute/RunProcedure', 'deploy.execute'],
  ['/deploy/terminal/ws', 'terminal.access'], ['/idp/api/v3/core/groups/', 'idp.manage']
]) {
  const url = path + '?allowed_groups=app.access'
  for (const grants of [[], ['tpu-dev-admins'], [grant + '-other'], ['app.access']]) {
    await check(host, url, 202, 403, { grants, source: external })
  }
  await check(host, url, 202, 200, { grants: [grant], source: external })
  assert.equal(calls[0].path, '/oauth2/auth?allowed_groups=' + grant)
}
await check(host, '/deploy/execute/RunAction', 202, 403, { ...developer, body: 'sample' })
await check(host, '/deploy/execute', 202, 403, { ...developer, body: 'sample' })
await check(host, '/deploy/actions', 202, 200, developer)
for (const path of ['/logs/', '/database/', '/deploy/', '/idp/if/admin/']) {
  await check(host, path + '?rd=/elsewhere', 401, 200, { source: external, content: 'service-4180' })
  assert.equal(calls.at(-1).path, '/oauth2/start')
  assert.equal(calls.at(-1).headers['x-auth-request-redirect'], 'https://' + host + path)
  await check(host, path, 202, 403, { ...admin, headers: { origin: 'https://other.invalid' } })
}
await check(host, '/deploy/', 202, 403, { grants: ['logs.read', 'database.access'] })
await check(host, '/deploy/actions', 202, 200, { ...admin, content: 'service-9120' })
await check(host, '/deploy/assets/test.js', 202, 200, { ...admin, content: 'service-9120' })
assert.equal(calls.at(-1).path, '/assets/test.js')
assert.equal(calls.at(-1).headers.cookie, undefined)
await check(host, '/deploy/user', 401, 401, admin)
await check(host, '/deploy/user', 202, 200, { ...admin, content: 'service-9120' })
await check(host, '/deploy/execute/RunAction', 202, 200, {
  ...admin, body: 'sample', headers: { authorization: 'Bearer client' }, content: 'service-9120'
})
assert.equal(calls.at(-1).path, '/execute/RunAction')
assert.equal(calls.at(-1).body, 'sample')
const all = '__Host-id=komodo; dev_pgadmin=postgres; __Secure-tpu_dev=gateway'
for (const path of ['/deploy/ws/terminal', '/deploy/ws/periphery', '/deploy/listener/abc', '/deploy/auth/login', '/deploy/auth/login/LoginLocalUser', '/deploy/auth/token'])
  await check(host, path, 202, 404, admin)
await check(host, '/deploy/auth/login/ExchangeForJwt', 202, 200, { ...admin, body: '{}' })
await check(host, '/deploy/auth/oidc/callback?code=test', 202, 200, { ...admin, cookie: all })
assert.equal(calls.at(-1).headers.cookie, '__Host-id=komodo')
assert.equal(calls.at(-1).path, '/auth/oidc/callback?code=test')
await check(host, '/database/oauth2/authorize', 202, 200, { ...developer, cookie: all })
assert.equal(calls.at(-1).headers.cookie, 'dev_pgadmin=postgres')
assert.equal(calls.at(-1).headers['x-script-name'], '/database')
const page = await check(host, '/database/browser/', 202, 200, developer)
assert.equal(page.headers['referrer-policy'], 'same-origin')
const referer = 'https://' + host + '/database/browser/'
await check(host, '/database/preferences/', 202, 200, {
  ...developer, cookie: all, headers: { referer, 'X-pgA-CSRFToken': 'sample' }
})
assert.equal(calls.at(-1).headers.referer, referer)
assert.equal(calls.at(-1).headers['x-pga-csrftoken'], 'sample')
for (const path of ['/', '/logs/', '/deploy/']) {
  const other = await check(host, path, 202, 200, admin)
  assert.equal(other.headers['referrer-policy'], 'no-referrer')
}
await check(host, '/deploy/terminal/', 202, 403, admin)
await check(host, '/deploy/terminal/ws', 202, 403, developer)
await check(host, '/deploy/terminal/', 202, 200, { grants: ['terminal.access'], content: 'service-9090' })
for (const slug of ['komodo', 'pgadmin'])
  await check(host, '/idp/application/o/tpu-dev-' + slug + '/.well-known/openid-configuration', 401, 200, { source: external })
const session = 'authentik_session=sample'
const csrf = 'authentik_csrf=sample'
const cookie = [session, gateway, '__Secure-tpu_dev_csrf=gateway', csrf].join('; ')
await check(host, '/idp/', 401, 302)
for (const path of ['/idp/application/o/authorize/?client_id=sample', '/idp/if/flow/tpu-sign-in/',
  '/idp/if/admin/', '/idp/if/flow/initial-setup/']) {
  await check(host, path, 401, 200, { cookie, content: 'service-9000' })
  assert.equal(calls.length, 1)
  assert.equal(calls[0].path, path)
  assert.equal(calls[0].headers.host, host)
  assert.equal(calls[0].headers['x-forwarded-proto'], 'https')
  assert.deepEqual(calls[0].headers.cookie.split(/; */), [session, csrf])
}
for (const path of ['/idp/if/admin/', '/idp/if/admin/users/']) {
  await check(host, path, 202, 403, developer)
  await check(host, path, 202, 200, { ...admin, content: 'service-9000' })
  assert.equal(calls[0].path, '/oauth2/auth?allowed_groups=idp.manage')
}
await check(host, '/idp/if/flow/initial-setup/', 202, 403, admin)
assert.equal(calls.length, 0)
await check(host, '/idp/if/flow/tpu-sign-in/', 401, 200, { source: external, content: 'service-9000' })
await check(host, '/idp/if/flow/tpu-sign-in/', 401, 403, { source: external, body: 'sample', headers: { origin: 'https://other.invalid' } })
const headers = { authorization: 'Basic sample', 'content-type': 'application/x-www-form-urlencoded' }
await check(host, '/idp/application/o/token/', 401, 200, { headers, body: 'code=sample', source: external, content: 'service-9000' })
assert.equal(calls.length, 1)
assert.equal(calls[0].headers.authorization, headers.authorization)
assert.equal(calls[0].headers['content-type'], headers['content-type'])
assert.equal(calls[0].method, 'POST')
assert.equal(calls[0].body, 'code=sample')
console.log('Nginx integration checks passed for', requests, 'HTTPS requests')
process.exit(0)
