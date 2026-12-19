const encoder = new TextEncoder()
const oauth = 'https://oauth2.googleapis.com/token'
const uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/
const bytes = value => encoder.encode(value)
const b64 = data => btoa(String.fromCharCode(...data)).replaceAll('+', '-').replaceAll('/', '_').replace(/=+$/, '')
const encode = obj => b64(bytes(JSON.stringify(obj)))
const digest = async value => b64(new Uint8Array(await crypto.subtle.digest('SHA-256', bytes(value))))
const error = (status, message) => Response.json({ error: message }, { status })
const done = () => new Response(null, { status: 204 })
let cached

async function postGoogle(url, options) {
  // Workers with compatibility date 2025-04-01 support only manual and follow.
  const response = await fetch(url, {
    ...options, method: 'POST', redirect: 'manual', signal: AbortSignal.timeout(10000)
  })
  if (response.status >= 300 && response.status < 400) throw new Error('Unexpected Google redirect')
  return response
}

async function accessToken(account) {
  const now = Math.floor(Date.now() / 1000)
  if (cached?.key === account.private_key_id && cached?.expires > now) return cached.token
  const pem = account.private_key.replace(/-----[^-]+-----|\s/g, '')
  const algorithm = { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' }
  const key = await crypto.subtle.importKey('pkcs8', Uint8Array.from(atob(pem), c => c.charCodeAt(0)),
    algorithm, false, ['sign'])
  const unsigned = encode({ alg: 'RS256', typ: 'JWT' }) + '.' + encode({
    iss: account.client_email, aud: oauth, iat: now, exp: now + 3600,
    scope: 'https://www.googleapis.com/auth/firebase.messaging'
  })
  const signature = await crypto.subtle.sign(algorithm, key, bytes(unsigned))
  const response = await postGoogle(oauth, {
    body: new URLSearchParams({
      grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer',
      assertion: unsigned + '.' + b64(new Uint8Array(signature))
    })
  })
  const result = await response.json()
  if (!response.ok || !result.access_token) throw new Error('OAuth failed')
  cached = { key: account.private_key_id, token: result.access_token, expires: now + result.expires_in - 60 }
  return cached.token
}

async function deliver(env, id, device, payload) {
  const data = { device: id, payload: JSON.stringify(payload), source: 'FCM' }
  if (payload.receipt === true) data.event = crypto.randomUUID()
  if (bytes(JSON.stringify(data)).length > 4000) return error(413, 'Payload exceeds FCM limit')
  let account
  try {
    account = JSON.parse(env.FIREBASE_SERVICE_ACCOUNT)
    if (!account?.private_key || !account.client_email || !account.private_key_id) throw new Error()
  } catch {
    return error(503, 'Invalid FIREBASE_SERVICE_ACCOUNT')
  }
  const project = account.project_id
  if (typeof project !== 'string' || !/^[a-z][a-z0-9-]*[a-z0-9]$/.test(project)) {
    return error(503, 'Invalid Firebase project ID')
  }
  let token
  try { token = await accessToken(account) }
  catch { return error(502, 'Firebase OAuth failed') }
  const response = await postGoogle('https://fcm.googleapis.com/v1/projects/' + project + '/messages:send', {
    headers: { Authorization: 'Bearer ' + token, 'Content-Type': 'application/json' },
    body: JSON.stringify({ message: { token: device.token, data, android: { priority: 'HIGH' } } })
  })
  const result = await response.json()
  if (response.status === 401) cached = undefined
  if (result.error?.details?.some(item => item.errorCode === 'UNREGISTERED')) {
    return error(410, 'Device token expired')
  }
  if (!response.ok) return error(response.status === 429 ? 429 : 502, 'FCM rejected notification')
  return Response.json({ accepted: true, id: result.name, event: data.event }, { status: 202 })
}

async function handle(request, env) {
  const path = new URL(request.url).pathname
  if (path === '/health' && request.method === 'GET') return Response.json({ ok: true, receipts: true })
  const receipt = path.match(/^\/api\/receipt\/([^/]+)\/([^/]+)$/)
  if (receipt && uuid.test(receipt[1]) && uuid.test(receipt[2])) {
    const [, device, event] = receipt
    const token = request.headers.get('Authorization')?.match(/^Bearer (\S+)$/)?.[1]
    if (!token) return error(401, 'Unauthorized')
    const read = request.method === 'GET'
    if (read) {
      if (token !== env.WEBHOOK_TOKEN) return error(401, 'Unauthorized')
    } else {
      if (request.method !== 'POST') return error(405, 'Method not allowed')
      const row = await env.DB.prepare('SELECT key_hash FROM devices WHERE id=?').bind(device).first()
      if (!row || await digest(token) !== row.key_hash) return error(401, 'Unauthorized')
    }
    await env.DB.prepare('CREATE TABLE IF NOT EXISTS receipts(device TEXT,event TEXT,received INTEGER,opened INTEGER,PRIMARY KEY(device,event))').bind().run()
    if (read) {
      const result = await env.DB.prepare('SELECT received,opened FROM receipts WHERE device=? AND event=? AND received>?')
        .bind(device,event,Date.now()-7*86400000).first()
      return Response.json(result || { received: null, opened: null })
    }
    const state = new URL(request.url).searchParams.get('state')
    if (!['received','opened'].includes(state)) return error(400, 'Invalid receipt')
    const now = Date.now()
    await env.DB.prepare('DELETE FROM receipts WHERE received<?').bind(now-7*86400000).run()
    await env.DB.prepare('INSERT INTO receipts VALUES(?,?,?,?) ON CONFLICT(device,event) DO UPDATE SET opened=coalesce(receipts.opened,excluded.opened)')
      .bind(device,event,now,state === 'opened' ? now : null).run()
    return done()
  }
  const registration = path === '/api/register' && request.method === 'POST'
  const [, type, id] = path.match(/^\/api\/(webhook|device)\/([^/]+)$/) || []
  const send = type === 'webhook' && request.method === 'POST'
  const manage = type === 'device' && ['PUT', 'DELETE'].includes(request.method)
  if (!registration && (!(send || manage) || !uuid.test(id))) return error(404, 'Unknown endpoint')
  const bearer = request.headers.get('Authorization')?.match(/^Bearer (\S+)$/)?.[1]
  const denied = () => error(401, 'Unauthorized')
  if (!bearer) return denied()
  if (!manage && bearer !== (registration ? env.REGISTER_TOKEN : env.WEBHOOK_TOKEN)) return denied()
  let device
  if (!registration) {
    device = await env.DB.prepare('SELECT key_hash, token FROM devices WHERE id=?').bind(id).first()
    if (!device) return manage && request.method === 'DELETE' ? done() : error(404, 'Unknown device')
    if (manage && device.key_hash !== await digest(bearer)) return denied()
    if (request.method === 'DELETE') {
      await env.DB.prepare('DELETE FROM devices WHERE id=? AND key_hash=?').bind(id, device.key_hash).run()
      return done()
    }
  }
  if (!request.headers.get('Content-Type')?.startsWith('application/json')) return error(415, 'JSON required')
  if (Number(request.headers.get('Content-Length')) > 16384) return error(413, 'Request too large')
  const raw = await request.text()
  if (bytes(raw).length > 16384) return error(413, 'Request too large')
  let body
  try { body = JSON.parse(raw) } catch { return error(400, 'Invalid JSON') }
  if (!body || Array.isArray(body) || typeof body !== 'object') return error(400, 'Expected JSON object')
  if (send) {
    const allowed = (env.ALLOWED_IPS || '').split(',').map(ip => ip.trim()).filter(Boolean)
    const ip = request.headers.get('CF-Connecting-IP')
    if (allowed.length && !allowed.includes(ip)) return error(403, 'IP denied')
    const limit = Number(env.REQUESTS_PER_MINUTE)
    if (Number.isInteger(limit) && limit > 0) {
      await env.DB.prepare('CREATE TABLE IF NOT EXISTS limits(device TEXT PRIMARY KEY,minute INTEGER,hits INTEGER)').bind().run()
      const row = await env.DB.prepare('INSERT INTO limits VALUES(?,?,1) ON CONFLICT(device) DO UPDATE SET minute=excluded.minute,hits=CASE WHEN limits.minute=excluded.minute THEN hits+1 ELSE 1 END RETURNING hits')
        .bind(id,Math.floor(Date.now()/60000)).first()
      if (row.hits > limit) return error(429, 'Rate limited')
    }
    try { return await deliver(env, id, device, body) }
    catch { return error(502, 'FCM request failed') }
  }
  if (typeof body.token !== 'string' || !/^\S{1,4096}$/.test(body.token)) return error(400, 'Invalid device token')
  if (registration) {
    if (!uuid.test(body.id) || !uuid.test(body.key)) return error(400, 'Invalid device identity')
    const result = await env.DB.prepare(
      'INSERT INTO devices(id,key_hash,token,updated_at) VALUES(?,?,?,?) ON CONFLICT(token) DO UPDATE SET id=excluded.id,key_hash=excluded.key_hash,updated_at=excluded.updated_at'
    ).bind(body.id, await digest(body.key), body.token, Date.now()).run()
    if (!result.success) return error(500, 'Registration failed')
  } else {
    await env.DB.prepare('UPDATE devices SET token=?,updated_at=? WHERE id=? AND key_hash=?')
      .bind(body.token, Date.now(), id, device.key_hash).run()
  }
  return done()
}

export default {
  async fetch(request, env) {
    try { return await handle(request, env) }
    catch { return error(502, 'Check the Worker, database and Firebase configuration') }
  }
}
