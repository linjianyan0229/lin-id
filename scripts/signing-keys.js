import fs from 'node:fs/promises'
import path from 'node:path'
import crypto from 'node:crypto'
const [command, filename, kid] = process.argv.slice(2)
if (!['init', 'prepare', 'activate', 'retire'].includes(command) || !filename)
  throw new Error('Usage: node scripts/signing-keys.js init|prepare|activate|retire <file> [old-kid]')
const target = path.resolve(filename),
  pending = target + '.next'
await fs.mkdir(path.dirname(target), { recursive: true })
let keys = []
try {
  const raw = JSON.parse(await fs.readFile(target, 'utf8'))
  keys = raw.keys || [raw]
} catch (e) {
  if (e.code !== 'ENOENT') throw e
  if (command !== 'init') throw e
}
const publicKey = (k) => ({ kty: k.kty, n: k.n, e: k.e, kid: k.kid, use: 'sig', alg: 'RS256' })
const generate = () => ({
  ...crypto.generateKeyPairSync('rsa', { modulusLength: 2048 }).privateKey.export({ format: 'jwk' }),
  kid: crypto.randomUUID(),
  use: 'sig',
  alg: 'RS256',
})
if (command === 'init') {
  if (keys.length) throw new Error('Key file already exists')
  keys = [generate()]
} else if (command === 'prepare') {
  const next = generate()
  await fs.writeFile(pending, JSON.stringify(next), { mode: 0o600, flag: 'wx' })
  keys.push(publicKey(next))
} else if (command === 'activate') {
  const next = JSON.parse(await fs.readFile(pending, 'utf8'))
  if (!keys.some((k) => k.kid === next.kid && !k.d))
    throw new Error('Publish the pending public key before activation')
  keys = [next, ...keys.filter((k) => k.kid !== next.kid).map(publicKey)]
} else {
  const old = keys.find((k) => k.kid === kid)
  if (!old || old.d) throw new Error('Only a retained public key can be retired')
  keys = keys.filter((k) => k.kid !== kid)
}
await fs.mkdir(path.dirname(target), { recursive: true })
const tmp = target + '.' + crypto.randomUUID() + '.tmp'
await fs.writeFile(tmp, JSON.stringify({ keys }, null, 2), { mode: 0o600, flag: 'wx' })
await fs.rename(tmp, target)
if (command === 'activate') await fs.unlink(pending)
console.log(
  JSON.stringify({
    operation: command,
    activeKid: keys.find((k) => k.d)?.kid,
    publishedKids: keys.map((k) => k.kid),
    at: new Date().toISOString(),
  }),
)
