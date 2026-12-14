import { createServer } from 'node:http'
import { timingSafeEqual } from 'node:crypto'
import { homedir } from 'node:os'
import { join } from 'node:path'
import { pathToFileURL } from 'node:url'
import { CopilotClient, RuntimeConnection } from '@microsoft/copilot-sdk'

function toPrompt(messages) {
  const [system, ...turns] = messages
  if (system.role !== 'system' || typeof system.content !== 'string' || !turns.length) throw Error()
  const attachments = []
  const prompt = turns.map(({ role, content }) => {
    if (role !== 'user' && role !== 'assistant') throw Error()
    const text = typeof content === 'string' ? content : content.map(part => {
      if (part.type === 'text' && typeof part.text === 'string') return part.text
      if (part.type !== 'image_url') throw Error()
      const [, mimeType, data] = /^data:(image\/(?:png|jpeg|webp));base64,([A-Za-z0-9+/]+=*)$/.exec(part.image_url.url)
      attachments.push({ type: 'blob', data, mimeType })
      return '[Image ' + attachments.length + ']'
    }).join('\n')
    return role + ': ' + text
  }).join('\n\n')
  return { instructions: system.content, prompt, attachments }
}

async function stream(client, res, model, { instructions, prompt, attachments }) {
  const session = await client.createSession({
    model, enableConfigDiscovery: false, tools: { availableTools: [] },
    permissions: { onRequest: () => ({ kind: 'denied-by-rules', rules: [] }) },
    events: { streaming: true }, systemMessage: { mode: 'replace', content: instructions }
  })
  const abort = () => { if (!res.writableEnded) void session.abort().catch(() => {}) }
  res.once('close', abort)
  try {
    if (res.destroyed) return
    res.writeHead(200, { 'Content-Type': 'text/event-stream', 'Cache-Control': 'no-store' })
    res.flushHeaders()
    let sent = ''
    function delta(content) {
      if (content && !res.destroyed) {
        sent += content
        res.write('data: ' + JSON.stringify({ choices: [{ delta: { content } }] }) + '\n\n')
      }
    }
    session.on('assistant.message_delta', event => {
      if (!event.agentId) delta(event.data.deltaContent)
    })
    const reply = await session.sendAndWait({ prompt, attachments }, 600_000)
    const complete = reply?.data.content
    if (!complete || !complete.startsWith(sent)) throw Error()
    delta(complete.slice(sent.length))
    res.end('data: {"choices":[{"delta":{},"finish_reason":"stop"}]}\n\ndata: [DONE]\n\n')
  } finally {
    res.off('close', abort)
    await session.disconnect().catch(() => {})
    await client.deleteSession(session.sessionId).catch(() => {})
  }
}

export function bridge(client, key) {
  if (!/^[a-zA-Z0-9-]+\.[a-zA-Z0-9_-]{32,}$/.test(key ?? '')) throw Error('Invalid FRETLOGIC_PAIRING_KEY')
  const login = key.split('.')[0].toLowerCase()
  const expected = Buffer.from('Bearer ' + key)
  let busy = false
  return createServer(async (req, res) => {
    const fail = code => res.writeHead(code).end()
    const auth = Buffer.from(req.headers.authorization ?? '')
    if (auth.length !== expected.length || !timingSafeEqual(auth, expected)) return fail(401)
    const listing = req.method === 'GET' && req.url === '/v1/models'
    if (!listing && !(req.method === 'POST' && req.url === '/v1/chat/completions')) return fail(404)
    if (busy) return fail(429)
    busy = true
    try {
      const auth = await client.getAuthStatus()
      if (!auth.isAuthenticated || auth.login?.toLowerCase() !== login ||
          !['user', 'account', 'gh-cli'].includes(auth.authType)) return fail(403)
      const models = (await client.listModels()).filter(m =>
        m.provider?.kind === 'copilot' && m.policy?.state !== 'disabled')
      if (listing) {
        res.writeHead(200, { 'Content-Type': 'application/json' })
        return res.end(JSON.stringify({ data: models.map(({ id }) => ({ id })) }))
      }
      const chunks = []
      let length = 0
      for await (const chunk of req) {
        if ((length += chunk.length) > 64 * 1024 * 1024) return fail(413)
        chunks.push(chunk)
      }
      let input, model
      try {
        const body = JSON.parse(Buffer.concat(chunks))
        model = models.find(m => m.id === body.model)
        input = toPrompt(body.messages)
        if (!model || !body.stream || (input.attachments.length && !model.capabilities.supports.vision)) return fail(400)
      } catch { return fail(400) }
      if (!res.destroyed) await stream(client, res, model.id, input)
    } catch {
      if (res.headersSent) res.destroy()
      else if (!res.destroyed) fail(502)
    } finally {
      busy = false
    }
  })
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const key = process.env.FRETLOGIC_PAIRING_KEY
  delete process.env.FRETLOGIC_PAIRING_KEY
  process.env.COPILOT_TELEMETRY_DISABLED = 'true'
  const client = new CopilotClient({
    mode: 'empty',
    runtime: RuntimeConnection.forSpawnedStdio({ baseDirectory: process.env.COPILOT_HOME || join(homedir(), '.copilot') }),
    github: { useLoggedInUser: true }, observability: { logLevel: 'none' }
  })
  const server = bridge(client, key)
  await client.start()
  server.listen(41739, '127.0.0.1', () => console.log('FretLogic Copilot listening on 127.0.0.1:41739'))
  const stop = async () => {
    server.close()
    server.closeAllConnections()
    await client.stop()
  }
  process.once('SIGINT', stop)
  process.once('SIGTERM', stop)
}
