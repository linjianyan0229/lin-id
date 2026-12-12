import fs from 'node:fs/promises'
import path from 'node:path'
import EmbeddedPostgres from 'embedded-postgres'
import { SMTPServer } from 'smtp-server'
import { simpleParser } from 'mailparser'
import express from 'express'
const base = path.resolve('.local')
await fs.mkdir(base, { recursive: true })
const databaseDir = path.join(base, 'postgres')
const postgres = new EmbeddedPostgres({
  databaseDir,
  user: 'linyan',
  password: 'local-development-only',
  port: Number(process.env.DB_PORT || 5432),
  persistent: true,
  autoRehydrateSymlinks: true,
  initdbFlags: ['--encoding=UTF8', '--locale=C'],
})
try {
  await fs.access(path.join(databaseDir, 'PG_VERSION'))
} catch {
  await postgres.initialise()
}
await postgres.start()
const client = postgres.getPgClient()
await client.connect()
for (const name of ['linyan', 'linyan_test']) {
  const result = await client.query('select 1 from pg_database where datname=$1', [name])
  if (!result.rowCount) await client.query('CREATE DATABASE ' + name)
}
await client.end()
const messages = []
const smtp = new SMTPServer({
  disabledCommands: ['AUTH', 'STARTTLS'],
  authOptional: true,
  onData(stream, session, done) {
    simpleParser(stream)
      .then((mail) => {
        messages.unshift({
          id: crypto.randomUUID(),
          to: mail.to?.text,
          subject: mail.subject,
          text: mail.text,
          date: new Date().toISOString(),
        })
        messages.splice(100)
        done()
      })
      .catch(done)
  },
})
smtp.listen(1025, '127.0.0.1')
const inbox = express()
inbox.get('/api/messages', (req, res) => res.json(messages))
inbox.get('/', (req, res) =>
  res
    .type('html')
    .send(
      '<!doctype html><html><meta charset="utf-8"><title>Local inbox</title><style>body{font:16px system-ui;max-width:900px;margin:40px auto;padding:20px}article{border:1px solid #ddd;border-radius:16px;padding:20px;margin:20px 0}pre{white-space:pre-wrap}</style><h1>Local development inbox</h1><p>SMTP :1025 · Messages remain in memory. Refresh to update.</p><main></main><script>fetch("/api/messages").then(r=>r.json()).then(items=>{for(const item of items){const el=document.createElement("article");const title=document.createElement("h2");title.textContent=item.subject;const body=document.createElement("pre");body.textContent=item.to+"\\n"+item.text;el.append(title,body);document.querySelector("main").append(el)}})</script></html>',
    ),
)
const web = inbox.listen(8025, '127.0.0.1')
console.log('PostgreSQL :5432 · SMTP :1025 · Local inbox http://127.0.0.1:8025')
let closing = false
async function stop() {
  if (closing) return
  closing = true
  web.close()
  smtp.close()
  await postgres.stop()
  process.exit(0)
}
process.on('SIGINT', stop)
process.on('SIGTERM', stop)
