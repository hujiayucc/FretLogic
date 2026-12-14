import test from 'node:test'
import assert from 'node:assert/strict'
import { once } from 'node:events'
import { bridge } from './bridge.mjs'

async function setup(t) {
  const key = 'tester.' + 'x'.repeat(40)
  const client = {
    login: 'tester',
    async getAuthStatus() { return { isAuthenticated: true, authType: 'user', login: this.login } },
    async listModels() {
      return [
        { id: 'vision', provider: { kind: 'copilot' }, capabilities: { supports: { vision: true } } },
        { id: 'external' }
      ]
    },
    async createSession(options) {
      this.options = options
      return {
        sessionId: 'test',
        on(name, listener) { assert.equal(name, 'assistant.message_delta'); this.emit = listener },
        async sendAndWait(input) {
          client.input = input
          this.emit({ data: { deltaContent: '{"kind":' } })
          if (client.disconnect) {
            await new Promise(resolve => setTimeout(resolve, 40))
            throw Error()
          }
          return { data: { content: '{"kind":"chords"}' } }
        },
        async disconnect() { client.closed = true }
      }
    },
    async deleteSession(id) { assert.equal(id, 'test'); this.deleted = true }
  }
  const server = bridge(client, key)
  server.listen(0, '127.0.0.1')
  await once(server, 'listening')
  t.after(() => { server.close(); server.closeAllConnections() })
  const url = 'http://127.0.0.1:' + server.address().port + '/v1/'
  const headers = { Authorization: 'Bearer ' + key }
  const messages = [{ role: 'system', content: 'score only' },
    { role: 'user', content: [{ type: 'image_url', image_url: { url: 'data:image/jpeg;base64,YQ==' } }] },
    { role: 'assistant', content: '{"chords":' }, { role: 'user', content: 'continue' }]
  function send(model = 'vision') {
    return fetch(url + 'chat/completions', {
      method: 'POST', headers, body: JSON.stringify({ messages, model, stream: true })
    })
  }
  return { client, url, headers, send, messages }
}

test('requires pairing and a matching Copilot account, excludes other billing routes', async t => {
  const { client, url, headers, send } = await setup(t)
  assert.equal((await fetch(url + 'models')).status, 401)
  assert.deepEqual(await (await fetch(url + 'models', { headers })).json(), { data: [{ id: 'vision' }] })
  assert.equal((await send('external')).status, 400)
  client.login = 'another'
  assert.equal((await send()).status, 403)
  assert.equal(client.input, undefined)
})

test('streams exact suffix, inline image and prior text without tools', async t => {
  const { client, send, messages } = await setup(t)
  const stream = await (await send()).text()
  const chunks = stream.trim().split('\n\n')
  assert.equal(chunks.pop(), 'data: [DONE]')
  assert.equal(chunks.map(c => JSON.parse(c.slice(6)).choices[0].delta.content).join(''), '{"kind":"chords"}')
  assert.deepEqual(client.options.tools.availableTools, [])
  assert.equal(client.options.permissions.onRequest().kind, 'denied-by-rules')
  assert.equal(client.input.attachments[0].data, 'YQ==')
  assert.match(client.input.prompt, /assistant: \{"chords":/)
  assert.ok(client.closed && client.deleted)
  messages[1].content[0].image_url.url = 'file:///private'
  assert.equal((await send()).status, 400)
})

test('interrupted SDK output retains its prefix and does not fake completion', async t => {
  const { client, send } = await setup(t)
  client.disconnect = true
  const reader = (await send()).body.getReader()
  const first = new TextDecoder().decode((await reader.read()).value)
  assert.match(first, /kind/)
  assert.doesNotMatch(first, /DONE/)
  await assert.rejects(reader.read())
  assert.ok(client.closed && client.deleted)
})
