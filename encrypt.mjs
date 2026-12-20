// Run on a trusted sender with Node.js 20+. Never deploy your shared key to the Worker.
import { createCipheriv, randomBytes } from 'node:crypto'
import { pathToFileURL } from 'node:url'

export function seal(payload,base64Key) {
  if (!payload || typeof payload !== 'object' || Array.isArray(payload)) throw Error('Expected JSON object')
  const key = Buffer.from(base64Key,'base64')
  if (key.length !== 32) throw Error('Expected 32 random bytes encoded in Base64')
  const iv = randomBytes(12)
  const cipher = createCipheriv('aes-256-gcm',key,iv)
  cipher.setAAD(Buffer.from('Notify/v1'))
  const bytes = Buffer.concat([cipher.update(JSON.stringify(payload),'utf8'),cipher.final(),cipher.getAuthTag()])
  return {alg:'A256GCM',iv:iv.toString('base64'),encrypted:bytes.toString('base64')}
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  let input=''
  process.stdin.setEncoding('utf8')
  for await (const chunk of process.stdin) input+=chunk
  console.log(JSON.stringify(seal(JSON.parse(input), process.env.NOTIFY_KEY)))
}
