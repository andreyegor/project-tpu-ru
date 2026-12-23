import assert from 'node:assert/strict'
import { spawnSync } from 'node:child_process'
import { once } from 'node:events'
import { renameSync, writeFileSync } from 'node:fs'
import http from 'node:http'
import https from 'node:https'

const env = process.env.TEST_ENV
const dev = env === 'dev'
const hosts = dev ? ['devproject.red.tpu.ru', 'adm.devproject.red.tpu.ru'] : ['project.tpu.ru']
const actions = JSON.parse(process.env.ACTIONS)
const dir = '/var/lib/project-maintenance'
const script = dir + '/maintenance.sh'
const loopback = '127.0.0.1'
const AsyncFunction = (async () => {}).constructor
assert.equal(actions.length, 6)

// Run the actual Action bodies against a local terminal stub, without Komodo.
async function action(operation, expected) {
  const name = env + '-maintenance-' + operation
  const { config } = actions.find(a => a.name === name)
  for (const setting of ['schedule_enabled', 'run_at_startup', 'webhook_enabled']) {
    assert.equal(config[setting], false)
  }
  const run = new AsyncFunction('komodo', 'console', config.file_contents)
  for (const code of ['1', undefined]) {
    await assert.rejects(run({
      execute_server_terminal: async (_, callbacks) => {
        if (code) callbacks.onFinish(code)
      }
    }, console), /Нет подтверждения/)
  }
  const output = []
  await run({
    async execute_server_terminal({ server, terminal, command }, callbacks) {
      assert.equal(server, dev ? 'project-dev-vm' : 'prodproject-vm')
      assert.equal(terminal, name)
      assert.equal(command, 'sh ' + script + ' ' + env + ' maintenance-' + operation)
      const result = spawnSync('sh', ['-c', command], { encoding: 'utf8' })
      assert.equal(result.status, 0, result.stderr)
      callbacks.onLine(result.stdout.trim())
      callbacks.onFinish(String(result.status))
    }
  }, { log: line => output.push(line) })
  assert.deepEqual(output, [env + ' maintenance=' + expected])
}

let auth = 202
let backend = 200
let calls = 0
async function serve(port) {
  const server = http.createServer((req, res) => {
    calls++
    if (port === 4180 && req.url.startsWith('/oauth2/auth')) {
      res.statusCode = auth
      res.setHeader('X-Auth-Request-Preferred-Username', '123')
    }
    if (port === 8080) res.statusCode = backend
    res.end('service-' + port)
  })
  server.listen(port, loopback)
  await once(server, 'listening')
}

async function check(host, path, status, { preview, method = 'GET', api, content } = {}) {
  const before = calls
  const req = https.request({
    hostname: loopback, servername: host, ca: process.env.TEST_CA, agent: false, path, method,
    headers: {
      host, 'X-Forwarded-For': loopback, 'X-SSL-Client-Verify': 'SUCCESS',
      'X-Auth-Request-Groups': 'tpu-dev-admins', 'X-Maintenance-Bypass': 'true'
    },
    ...(preview === 'foreign' && { cert: process.env.TEST_CA, key: process.env.FOREIGN_KEY }),
    ...(preview === 'monitor' && { cert: process.env.MONITOR_CERT, key: process.env.MONITOR_KEY }),
    ...(preview === true && { cert: process.env.CLIENT_CERT, key: process.env.CLIENT_KEY })
  })
  req.setTimeout(5000, () => req.destroy(new Error(path)))
  req.end(method === 'POST' ? 'sample' : undefined)
  const [res] = await once(req, 'response')
  res.setEncoding('utf8')
  let body = ''
  for await (const chunk of res) body += chunk
  assert.equal(res.statusCode, status, host + path)
  if (status === 503) {
    assert.equal(calls, before)
    assert.equal(res.headers['cache-control'], 'no-store')
    assert.equal(res.headers['retry-after'], '300')
    if (api) {
      assert.match(res.headers['content-type'], /^application\/json/)
      assert.deepEqual(JSON.parse(body), { error: 'maintenance' })
    } else {
      assert.match(res.headers['content-type'], /^text\/html/)
      assert.match(body, /Технические работы/)
    }
  }
  if (content) assert.equal(body, content, path)
  else if (status === 200) assert.match(body, /^(index-(admin|frontend)|service-\d+)$/)
  if (preview === 'monitor') assert.equal(calls - before, status === 200 ? 1 : 0)
}

const restarted = process.argv[2] === 'restarted'
if (!restarted) {
  await action('status', 'off')
  for (const [args, uid] of [
    [[dev ? 'prod' : 'dev', 'maintenance-on'], 0],
    [[env, 'maintenance-reset'], 0],
    [[env, 'maintenance-on', 'extra'], 0],
    [[env, 'maintenance-on'], 65534]
  ]) assert.equal(spawnSync('sh', [script, ...args], { uid }).status, 1)
  const busy = spawnSync('flock', [dir + '/environment', 'sh', script, env, 'maintenance-on'])
  assert.match(busy.stderr.toString(), /Cannot lock/)
  await action('status', 'off')
  await action('on', 'on')
  await action('on', 'on')
}
await action('status', 'on')
// No gateway or API listening. An administrator still needs the gateway on dev.
for (const host of hosts) {
  for (const path of ['/', '/projects/1', '/assets/test.js', '/docs-file/openapi.yaml']) {
    await check(host, path, 503)
  }
  for (const path of ['/api', '/api/', '/%61pi/files/test.png?q=1', '/dev/api/auth/login']) {
    await check(host, path, 503, { api: true, method: 'POST' })
  }
  await check(host, '/api/projects', 400, { preview: 'foreign' })
  await check(host, '/api/projects', dev ? 500 : 502, { preview: true })
}
if (!restarted) process.exit(0)

if (dev) {
  await serve(4180)
  await serve(9090)
  await serve(9000)
  await check(hosts[0], '/oauth2/callback', 200)
  await check(hosts[0], '/idp/if/flow/tpu-sign-in/', 200)
  auth = 403
  await check(hosts[0], '/logs/', 403)
  await check(hosts[0], '/deploy/', 403)
  await check(hosts[0], '/', 403, { preview: true })
  auth = 401
  await check(hosts[1], '/api/projects', 401, { preview: true })
  auth = 202
  await check(hosts[0], '/logs/', 200, { content: 'service-9090' })
  await check(hosts[0], '/deploy/', 200, { content: 'komodo-ui' })
  await check(hosts[0], '/api/projects', 503, { api: true })
  await check(hosts[0], '/api/projects', 502, { preview: true })
}
await serve(8080)
for (const host of hosts) {
  await check(host, '/', 503)
  await check(host, '/api/projects', 503, { api: true })
  if (dev) {
    await check(host, '/api/projects?limit=1', 200, { preview: 'monitor' })
    await check(host, '/api/projects?limit=2', 403, { preview: 'monitor' })
    await check(host, '/api/projects?limit=1', 403, { preview: 'monitor', method: 'POST' })
  }
  await check(host, '/', 200, { preview: true })
  backend = 403
  await check(host, '/api/projects', 403, { preview: true })
  backend = 200
  await check(host, '/api/projects', 200, { preview: true })
}
await action('off', 'off')
await action('off', 'off')
await action('status', 'off')
for (const host of hosts) {
  await check(host, '/', 200)
  await check(host, '/api/projects', 200)
}
writeFileSync(dir + '/on', '')
await check(hosts[0], '/api', 503, { api: true })
assert.equal(spawnSync('sh', [script, env, 'maintenance-status']).status, 1)
renameSync(dir + '/on', dir + '/missing-on')
renameSync(dir + '/off', dir + '/missing-off')
await check(hosts[0], '/', 503)
assert.equal(spawnSync('sh', [script, env, 'maintenance-off']).status, 1)
console.log(env, 'maintenance checks passed')
process.exit(0)
