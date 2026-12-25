import fs from 'node:fs/promises'
import path from 'node:path'
import { spawn } from 'node:child_process'
import pg from 'pg'
const state = path.resolve('.local/e2e')
await fs.mkdir(state, { recursive: true })
const admin = new pg.Client({
  host: '127.0.0.1',
  port: 5432,
  user: 'linyan',
  password: 'local-development-only',
  database: 'postgres',
})
await admin.connect()
if (!(await admin.query("select 1 from pg_database where datname='linyan_e2e'")).rowCount)
  await admin.query('create database linyan_e2e')
await admin.end()
const origin = process.env.ID_ORIGIN || 'http://127.0.0.1:5174'
const env = {
  ...process.env,
  PORT: '8082',
  DB_URL: 'jdbc:postgresql://127.0.0.1:5432/linyan_e2e',
  ID_ISSUER: origin,
  ID_ORIGIN: origin,
  ID_KEY_PATH: path.join(state, 'signing.jwk'),
  API_PROXY: 'http://127.0.0.1:8082',
  VITE_PORT: new URL(origin).port,
  LOCAL_STATE_DIR: state,
  BOOTSTRAP_PORT: '8083',
}
const children = []
function start(cmd, args, cwd = process.cwd(), extra = {}) {
  const c = spawn(cmd, args, { cwd, env: { ...env, ...extra }, windowsHide: true, stdio: 'inherit' })
  children.push(c)
  return c
}
start('java', ['-jar', 'target/linyan-id-0.3.0.jar'], path.resolve('server'))
start('node', ['node_modules/vite/bin/vite.js'])
for (let i = 0; i < 40; i++) {
  try {
    if ((await fetch(origin + '/actuator/health')).ok) break
  } catch {
    /* wait for development services */
  }
  await new Promise((r) => setTimeout(r, 500))
  if (i === 39) throw Error('E2E server did not become healthy')
}
await new Promise((resolve, reject) => {
  const c = start('node', ['scripts/setup-local.js'])
  c.on('exit', (code) => (code === 0 ? resolve() : reject(Error('E2E bootstrap failed'))))
})

console.log('E2E origin ' + origin + ' · DB linyan_e2e · state .local/e2e')
process.on('SIGINT', () => {
  for (const c of children) c.kill('SIGINT')
})
process.on('SIGTERM', () => {
  for (const c of children) c.kill('SIGTERM')
})
