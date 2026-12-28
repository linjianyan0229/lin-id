import { providerExamples } from './providerExamples'
export const errorStatuses = {
  GAME_SLUG_IN_USE: 409,
  GAME_URL_INVALID: 400,
  GAME_NOT_VERIFIED: 409,
  GAME_MAINTENANCE: 409,
  GAME_FRAME_BLOCKED: 409,
  GAME_HANDSHAKE_FAILED: 502,
  GAME_LAUNCH_INVALID_URL: 502,
  GAME_PROVIDER_UNAUTHORIZED: 401,
  GAME_TICKET_INVALID: 400,
  GAME_COVER_TOO_LARGE: 400,
  GAME_ICON_TOO_LARGE: 400,
  GAME_MEDIA_INVALID: 400,
  GAME_MEDIA_URL_INVALID: 400,
}
export const generic = {
  slug: 'star-realm',
  platformGameId: '<PLATFORM_GAME_ID>',
  authMode: 'HMAC_SHA256',
  ticketParam: 'ly_ticket',
  launchUrl: 'https://game.example.com/game',
  shareEmail: false,
}
const pretty = (value) => JSON.stringify(value, null, 2)
export function buildGuide(meta, game, t) {
  const d = (key) => t('admin.gameDocs.' + key)
  const { issuer, origin, verifyEndpoint, exchangeEndpoint, ackEndpoint, ticketTtlSeconds } = meta
  const { slug, platformGameId, authMode, ticketParam, launchUrl, shareEmail } = game
  const endpoints = { issuer, verifyEndpoint, exchangeEndpoint, ackEndpoint }
  const config = { platformGameId, authMode, ticketParam, launchUrl, shareEmail, ticketTtlSeconds }
  const common = { gameId: platformGameId, slug, timestamp: 1798160000 }
  const profile = {
    openId: 'pg_...',
    nickname: 'Lin',
    avatar: origin + '/api/v1/avatar/pg_...',
    locale: 'zh-CN',
    isNewPlayer: true,
    ...(shareEmail ? { email: 'player@example.test', emailVerified: true } : {}),
  }
  const auth = 'X-Linyan-Game-Id: ' + platformGameId + '\nX-Linyan-Platform-Secret: <YOUR_PLATFORM_SECRET>'
  const post = (title, url, input, output) => ({
    title,
    language: 'HTTP',
    code:
      'POST ' +
      url +
      '\nContent-Type: application/json\n' +
      auth +
      '\n\n' +
      pretty(input) +
      '\n\nHTTP 200\n' +
      pretty(output),
  })
  const push = (event, input, output) => ({
    title: event,
    language: 'HTTP',
    code: [
      'POST <AUTH_ENDPOINT_URL>',
      'Content-Type: application/json',
      'X-Linyan-Game-Id: ' + platformGameId,
      'X-Linyan-Timestamp: ' + common.timestamp,
      'X-Linyan-Nonce: <uuid>',
      authMode === 'BEARER_KEY'
        ? 'Authorization: Bearer <YOUR_PROVIDER_KEY>'
        : 'X-Linyan-Signature: v1=<hex>',
      '',
      pretty({ event, ...common, ...input }),
      '',
      'HTTP 200',
      pretty(output),
    ].join('\n'),
  })
  const verify = post(
    'provider/verify',
    verifyEndpoint,
    { version: '1.0' },
    {
      ok: true,
      platformGameId,
      slug,
      status: 'PENDING_VERIFY',
      handshakeStatus: 'UNVERIFIED',
      frameStatus: 'UNKNOWN',
      verifiedAt: null,
      providerVerifiedAt: '2026-12-25T00:00:00Z',
    },
  )
  const join = launchUrl.includes('?') ? '&' : '?'
  const modes = {
    A: [
      push('HANDSHAKE', {}, { ok: true }),
      push(
        'PLAYER_LAUNCH',
        { launchId: '<uuid>', ...profile },
        { ok: true, playerId: 'p1', launchUrl: launchUrl + join + 'code=<one_time_code>' },
      ),
      {
        title: 'sessionToken',
        language: 'JSON',
        code: pretty({ ok: true, playerId: 'p1', sessionToken: '<one_time_code>' }),
      },
    ],
    B: [
      {
        title: 'GET',
        language: 'HTTP',
        code: launchUrl + join + ticketParam + '=gt_...&ly_game=' + platformGameId + '&ly_lang=zh-CN',
      },
      post('tickets/exchange', exchangeEndpoint, { ticket: 'gt_...' }, profile),
      post('players/ack', ackEndpoint, { openId: profile.openId, providerPlayerId: 'p1' }, { ok: true }),
    ],
  }
  const examples = providerExamples({ ...config, verifyEndpoint })
  const csp = 'frame-ancestors ' + origin
  const headers = {
    Nginx: 'add_header Content-Security-Policy "' + csp + '" always;',
    Express: 'res.setHeader("Content-Security-Policy", "' + csp + '")',
    'Spring Boot': 'response.setHeader("Content-Security-Policy", "' + csp + '");',
  }
  const steps = [1, 2, 3, 4].map((i) => d('step' + i))
  const errors = Object.entries(errorStatuses).map(([code, status]) => ({
    code,
    status,
    message: t('errors.' + code),
    fix: t('admin.gameDocs.fixes.' + code),
  }))
  const notes = {
    A: t('admin.gameDocs.notesA', { param: ticketParam }),
    B: t('admin.gameDocs.notesB', { ttl: ticketTtlSeconds, param: ticketParam }),
  }
  const fence = (lang, code) => '~~~' + lang + '\n' + code + '\n~~~'
  const snippet = ({ title, language, code }) => '### ' + title + '\n\n' + fence(language, code)
  const samples = (values) =>
    Object.entries(values).map(([title, code]) => snippet({ title, language: title.split(' ')[0], code }))
  const markdown = [
    '# ' + t('page.adminGameDocs') + ' · ' + slug,
    '## ' + d('endpoints'),
    fence('json', pretty({ ...endpoints, ...config })),
    '## ' + d('steps'),
    steps.map((s, i) => i + 1 + '. ' + s).join('\n'),
    '## ' + d('protocol'),
    d('auth'),
    snippet(verify),
    ...Object.keys(modes).flatMap((key) => [
      '### ' + d('mode' + key),
      notes[key],
      ...modes[key].map(snippet),
    ]),
    '## ' + d('examples'),
    d('sampleNote'),
    ...samples(examples),
    '## ' + d('frame'),
    d('cookies'),
    ...samples(headers),
    '## ' + d('security'),
    d('safe'),
    ...errors.map((e) => '- ' + e.code + ' (' + e.status + ') ' + e.message + ' ' + e.fix),
  ].join('\n\n')
  return {
    endpoints,
    config: pretty(config),
    steps,
    modes,
    notes,
    verify,
    examples,
    headers,
    errors,
    markdown,
  }
}
