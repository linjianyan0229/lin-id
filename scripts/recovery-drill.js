import fs from 'node:fs/promises'
import path from 'node:path'
import crypto from 'node:crypto'
import assert from 'node:assert/strict'
import { spawn } from 'node:child_process'
import pg from 'pg'
import { request } from '@playwright/test'
import * as oidc from 'openid-client'
const id = Date.now().toString(),
  directory = path.resolve('.local/recovery-' + id),
  restored = 'linyan_recovery_' + id
await fs.mkdir(directory, { recursive: true })
const pgEnv = {
  ...process.env,
  PGHOST: '127.0.0.1',
  PGPORT: '5432',
  PGUSER: 'linyan',
  PGPASSWORD: 'local-development-only',
}
const connection = { host: '127.0.0.1', port: 5432, user: 'linyan', password: pgEnv.PGPASSWORD }
const source = process.env.RECOVERY_SOURCE || 'linyan_e2e'
if (source !== 'linyan_e2e') throw Error('This local drill only accepts local development databases')
const tools = path.resolve(process.env.PG_TOOLS_DIR || '.local/pg-tools')
const origin = 'http://127.0.0.1:8084',
  key = path.join(directory, 'signing.jwk')
await fs.copyFile(path.resolve('.local/e2e/signing.jwk'), key)
const credentials = JSON.parse(await fs.readFile('.local/e2e/dev-admin.json', 'utf8'))
let server, log
async function execute(command, args, env = pgEnv) {
  await new Promise((resolve, reject) => {
    const c = spawn(command, args, { env, windowsHide: true, stdio: ['ignore', 'ignore', 'pipe'] })
    let error = ''
    c.stderr.on('data', (d) => (error += d))
    c.on('error', reject)
    c.on('close', (code) =>
      code === 0 ? resolve() : reject(Error(command + ' failed: ' + error.slice(-1000))),
    )
  })
}
async function start(database) {
  log = await fs.open(path.join(directory, 'server-' + database + '-' + Date.now() + '.log'), 'a')
  server = spawn('java', ['-jar', 'target/linyan-id-0.2.0.jar'], {
    cwd: path.resolve('server'),
    env: {
      ...process.env,
      PORT: '8084',
      DB_URL: 'jdbc:postgresql://127.0.0.1:5432/' + database,
      ID_ISSUER: origin,
      ID_ORIGIN: origin,
      ID_KEY_PATH: key,
    },
    windowsHide: true,
    stdio: ['ignore', log.fd, log.fd],
  })
  for (let i = 0; i < 80; i++) {
    if (server.exitCode !== null) throw Error('Recovery backend exited; inspect local drill log')
    try {
      if ((await fetch(origin + '/actuator/health')).ok) return
    } catch {
      /* starting */
    }
    await new Promise((r) => setTimeout(r, 250))
  }
  throw Error('Recovery backend did not start')
}
async function stop() {
  if (!server) return
  const c = server
  server = null
  await new Promise((resolve) => {
    c.once('exit', resolve)
    c.kill()
  })
  await log.close()
}
async function secure(api, method, url, data, form = false) {
  const csrf = await (await api.get('/api/v1/auth/csrf')).json()
  return api[method](url, { headers: { [csrf.headerName]: csrf.token }, [form ? 'form' : 'data']: data })
}
const api = await request.newContext({ baseURL: origin })
async function jwks() {
  const body = await (await fetch(origin + '/oauth2/jwks')).json()
  assert(body.keys.every((k) => !k.d))
  return body.keys
}
async function counts(database) {
  const db = new pg.Client({ ...connection, database })
  await db.connect()
  const result = {}
  for (const table of [
    'id_user',
    'identity_email',
    'password_credential',
    'oauth2_registered_client',
    'oauth2_authorization_consent',
    'oauth2_authorization',
    'flyway_schema_history',
  ])
    result[table] = Number((await db.query('select count(*) from ' + table)).rows[0].count)
  await db.end()
  return result
}
let config, clientId, secret, subject
async function tokens() {
  const verifier = oidc.randomPKCECodeVerifier(),
    state = oidc.randomState(),
    nonce = oidc.randomNonce()
  const url = oidc.buildAuthorizationUrl(config, {
    redirect_uri: 'http://127.0.0.1:3998/callback',
    scope: 'openid profile email',
    code_challenge: await oidc.calculatePKCECodeChallenge(verifier),
    code_challenge_method: 'S256',
    state,
    nonce,
    prompt: 'consent',
  })
  let response = await api.get(url.href, { maxRedirects: 0, headers: { accept: 'text/html' } }),
    location = new URL(response.headers().location, origin)
  if (location.pathname === '/consent') {
    const csrf = await (await api.get('/api/v1/auth/csrf')).json(),
      body = new URLSearchParams({
        client_id: clientId,
        state: location.searchParams.get('state'),
        _csrf: csrf.token,
        decision: 'approve',
      })
    for (const s of ['openid', 'profile', 'email']) body.append('scope', s)
    response = await api.post('/oauth2/authorize', {
      data: body.toString(),
      headers: { 'content-type': 'application/x-www-form-urlencoded' },
      maxRedirects: 0,
    })
    location = new URL(response.headers().location, origin)
  }
  return oidc.authorizationCodeGrant(config, location, {
    pkceCodeVerifier: verifier,
    expectedState: state,
    expectedNonce: nonce,
  })
}
function validSignature(token, keys) {
  const [h, p, s] = token.split('.'),
    header = JSON.parse(Buffer.from(h, 'base64url'))
  const jwk = keys.find((k) => k.kid === header.kid)
  assert(jwk)
  assert(
    crypto.verify(
      'RSA-SHA256',
      Buffer.from(h + '.' + p),
      crypto.createPublicKey({ key: jwk, format: 'jwk' }),
      Buffer.from(s, 'base64url'),
    ),
  )
  return header.kid
}
try {
  await start(source)
  assert.equal((await secure(api, 'post', '/api/v1/auth/login', credentials, true)).status(), 200)
  subject = (await (await api.get('/api/v1/auth/me')).json()).id
  clientId = 'recovery-' + id
  const response = await secure(api, 'post', '/api/v1/admin/applications', {
    id: clientId,
    name: 'Recovery drill',
    type: 'CONFIDENTIAL',
    redirectUris: ['http://127.0.0.1:3998/callback'],
    scopes: ['openid', 'profile', 'email'],
    confirmed: true,
  })
  assert.equal(response.status(), 201)
  secret = (await response.json()).secret
  config = await oidc.discovery(
    new URL(origin),
    clientId,
    { client_secret: secret },
    oidc.ClientSecretBasic(secret),
    { execute: [oidc.allowInsecureRequests, oidc.enableNonRepudiationChecks] },
  )
  const first = await tokens(),
    oldKid = validSignature(first.id_token, await jwks())
  await stop()
  await start(source)
  assert.equal((await api.get('/api/v1/auth/me')).status(), 200)
  assert.equal((await oidc.fetchUserInfo(config, first.access_token, subject)).sub, subject)
  assert.equal(validSignature(first.id_token, await jwks()), oldKid)
  await stop()
  const before = await counts(source),
    dump = path.join(directory, 'database.dump')
  await execute(path.join(tools, 'pg_dump.exe'), [
    '--format=custom',
    '--no-owner',
    '--dbname=' + source,
    '--file=' + dump,
  ])
  const db = new pg.Client({ ...connection, database: 'postgres' })
  await db.connect()
  await db.query('create database ' + restored)
  await db.end()
  await execute(path.join(tools, 'pg_restore.exe'), [
    '--no-owner',
    '--exit-on-error',
    '--dbname=' + restored,
    dump,
  ])
  assert.deepEqual(await counts(restored), before)
  await start(restored)
  assert.equal((await api.get('/api/v1/auth/me')).status(), 200)
  assert.equal((await oidc.fetchUserInfo(config, first.access_token, subject)).sub, subject)
  await stop()
  await execute('node', ['scripts/signing-keys.js', 'prepare', key], process.env)
  await start(restored)
  const published = await jwks()
  assert.equal(published.length, 2)
  validSignature(first.id_token, published)
  config = await oidc.discovery(
    new URL(origin),
    clientId,
    { client_secret: secret },
    oidc.ClientSecretBasic(secret),
    { execute: [oidc.allowInsecureRequests, oidc.enableNonRepudiationChecks] },
  )
  await tokens()
  await stop()
  await execute('node', ['scripts/signing-keys.js', 'activate', key], process.env)
  await start(restored)
  const second = await tokens(),
    newKid = validSignature(second.id_token, published)
  assert.notEqual(newKid, oldKid)
  assert.equal((await oidc.fetchUserInfo(config, second.access_token, subject)).sub, subject)
  await stop()
  const report = {
    at: new Date().toISOString(),
    source,
    restored,
    checks: {
      sessionAfterRestart: true,
      grantAfterRestart: true,
      stableKid: true,
      dumpRestoreCounts: true,
      restoredSession: true,
      restoredUserInfo: true,
      keyOverlap: true,
      newKeySigning: true,
      noPrivateJWKS: true,
    },
    counts: before,
    oldKid,
    newKid,
    dumpSha256: crypto
      .createHash('sha256')
      .update(await fs.readFile(dump))
      .digest('hex'),
  }
  await fs.writeFile(path.join(directory, 'result.json'), JSON.stringify(report, null, 2))
  console.log(JSON.stringify(report, null, 2))
} finally {
  await stop()
  await api.dispose()
}
