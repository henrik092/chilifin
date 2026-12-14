import { describe, expect, it } from 'vitest'
import { redactTokens, type LockedAccount } from './tokenRedaction'

// Synthetic values only.
const serverId = 'f00dfeed0000000000000000000000aa'
const key = (user: string, server = serverId) =>
  JSON.stringify(['https://media.test', server, 'user-' + user])
const entry = (user: string, token: string, extra: Record<string, unknown> = {}) => ({
  key: key(user),
  server: 'https://media.test',
  userId: 'user-' + user,
  device: 'device-' + user,
  name: user,
  token,
  ...extra,
})
const ada: LockedAccount = { userId: 'user-Ada', serverId, tokens: [] }

describe('redactTokens', () => {
  it('empties only the protected user tokens and keeps everything else as it was', () => {
    const raw = JSON.stringify([entry('Ada', 'synthetic-ada'), entry('Bo', 'synthetic-bo'), { broken: 1 }])
    const out = redactTokens(raw, [ada])
    expect(JSON.parse(out)).toEqual([entry('Ada', ''), entry('Bo', 'synthetic-bo'), { broken: 1 }])
    expect(out).toBe(raw.replace('"synthetic-ada"', '""'))
  })
  it('handles cut-off data without a closing brace or quote', () => {
    const bo = JSON.stringify(entry('Bo', 'synthetic-bo'))
    const raw = `[${bo},{"name":"Ada","userId":"user-Ada","token":"synthetic-ad`
    const out = redactTokens(raw, [ada])
    expect(out).not.toContain('synthetic-ad')
    expect(out).toContain(bo)
    // The token named by the key alone is found as well, also when the value comes first.
    const reversed = `{"token":"synthetic-ada","key":${JSON.stringify(key('Ada'))}`
    expect(redactTokens(reversed, [ada])).not.toContain('synthetic-ada')
  })
  it('empties a token saved next to its own lock, even when no account is known as protected', () => {
    const raw = JSON.stringify([entry('Cy', 'synthetic-cy', { lock: { salt: [1] } })])
    expect(redactTokens(raw, [])).not.toContain('synthetic-cy')
  })
  it('empties tokens of entries that name no user only while some account is protected', () => {
    const raw = '[{"name":"?","token":"synthetic-unknown"}]'
    expect(redactTokens(raw, [])).toBe(raw)
    expect(redactTokens(raw, [ada])).not.toContain('synthetic-unknown')
  })
  it('matches the same UUID with a different spelling', () => {
    const raw = JSON.stringify([entry('Ada', 'synthetic-ada')])
    const alternate = { ...ada, serverId: 'F00DFEED-0000-0000-0000-0000000000AA' }
    expect(redactTokens(raw, [alternate])).not.toContain('synthetic-ada')
  })
  it('keeps the token of the same user id on another server', () => {
    const raw = JSON.stringify([
      { ...entry('Ada', 'synthetic-elsewhere'), key: key('Ada', 'another-server') },
    ])
    expect(redactTokens(raw, [ada])).toBe(raw)
  })
  it('removes a known token wherever it stands, also in text that is not JSON', () => {
    const known = { ...ada, tokens: ['synthetic-known'] }
    const raw =
      '{"tokn":"synthetic-known"} garbage synthetic-known ' + JSON.stringify(entry('Bo', 'synthetic-bo'))
    const out = redactTokens(raw, [known])
    expect(out).not.toContain('synthetic-known')
    expect(out).toContain('synthetic-bo')
  })
  it('keeps longer tokens intact and handles repeated keys in a damaged entry', () => {
    const bo = JSON.stringify(entry('Bo', 'synthetic-10'))
    const raw = `[${bo},{"userId":"user-Ada","token":"older","token":"synthetic-1"}]`
    const out = redactTokens(raw, [{ ...ada, tokens: ['synthetic-1'] }])
    expect(out).toBe(`[${bo},{"userId":"user-Ada","token":"","token":""}]`)
  })
  it('returns the data itself when nothing had to change', () => {
    const raw = JSON.stringify([entry('Bo', 'synthetic-bo')])
    expect(redactTokens(raw, [ada])).toBe(raw)
    expect(redactTokens('{not json', [ada])).toBe('{not json')
  })
})
