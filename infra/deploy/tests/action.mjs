import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'

const action = new (async () => {}).constructor('komodo', readFileSync(0, 'utf8'))
const config = { repo: 'andreyegor/project-tpu-ru', branch: 'dev' }
const info = { latest_hash: '123abcd', deployed_hash: '123abcd' }
let deployments = 0
let success = true
let refreshed = false
const client = {
  async write(method, params) {
    assert.equal(method, 'RefreshStackCache')
    assert.deepEqual(params, { stack: 'dev-backend' })
    refreshed = true
  },
  async read(method, params) {
    if (method === 'ListUpdates') {
      assert.equal(params.query['target.id'], 'stack-id')
      return { updates: [{ success }] }
    }
    assert.equal(method, 'GetStack')
    assert.equal(refreshed, true)
    refreshed = false
    return { _id: { $oid: 'stack-id' }, config, info }
  },
  async execute_and_poll(method, params) {
    assert.equal(method, 'DeployStack')
    assert.deepEqual(params, { stack: 'dev-backend' })
    deployments++
    return { success }
  },
}

await action(client)
success = false
await assert.rejects(action(client), /last Stack deploy/)
success = true
for (const bad of [null, '', 'not-a-commit']) {
  info.latest_hash = bad
  await assert.rejects(action(client), /verify/)
}
info.latest_hash = '456def0'
config.commit = '123abcd'
await assert.rejects(action(client), /rollback/)
config.commit = ''
info.remote_errors = [{}]
await assert.rejects(action(client), /verify/)
info.remote_errors = []
assert.equal(deployments, 0)
await action(client)
assert.equal(deployments, 1)
success = false
await assert.rejects(action(client), /deploy log/)
assert.equal(deployments, 2)
