/** A PIN-protected account as far as saved data can name it, plus plain tokens known for it. */
export type LockedAccount = { userId: string; serverId: string | null; tokens: string[] }

/** Jellyfin may write the same UUID with or without dashes. */
export function sameId(a: string, b: string) {
  const canonical = (id: string) => id.replace(/-/g, '').toLowerCase()
  return a === b || (/^[a-f0-9]{32}$/.test(canonical(a)) && canonical(a) === canonical(b))
}

type Frame = {
  object: boolean
  fields: Map<string, string | null>
  key?: string
  expectValue: boolean
  tokens: [number, number][]
}

function decode(literal: string): string | undefined {
  for (const text of [literal, literal + '"']) {
    try {
      const value = JSON.parse(text)
      if (typeof value === 'string') return value
    } catch {
      // Try the next form; a cut-off string has no closing quote.
    }
  }
  return undefined
}

/** The user and server id a saved key `[address, server id, user id]` names, if it can be read. */
function keyIds(key: string | null | undefined): { serverId: string | null; userId: string } | undefined {
  if (typeof key !== 'string') return undefined
  try {
    const parts = JSON.parse(key)
    if (Array.isArray(parts) && typeof parts[2] === 'string')
      return { serverId: typeof parts[1] === 'string' ? parts[1] : null, userId: parts[2] }
  } catch {
    // Unreadable key: the entry names no user through it.
  }
  return undefined
}

/**
 * Whether a saved entry's token must not stay readable: the entry has a lock of its own, names a
 * protected user, or names no user at all while some account is protected (it could be that one).
 * An entry of the same user on another server (by server id) keeps its token.
 */
function mustRedact(fields: Map<string, string | null>, locked: LockedAccount[]) {
  if (fields.has('lock')) return true
  const users: { serverId: string | null; userId: string }[] = []
  const fromKey = keyIds(fields.get('key'))
  if (fromKey) users.push(fromKey)
  const userId = fields.get('userId')
  if (typeof userId === 'string' && userId) users.push({ serverId: fromKey?.serverId ?? null, userId })
  if (users.length === 0) return locked.length > 0
  return users.some((u) =>
    locked.some(
      (l) => sameId(l.userId, u.userId) && !(l.serverId && u.serverId && !sameId(l.serverId, u.serverId)),
    ),
  )
}

/**
 * Empties the plain tokens of PIN-protected accounts in saved account data and changes nothing
 * else. The data may be damaged (cut off, wrong shape, not JSON at all), so it is scanned rather
 * than parsed: every object with a `token` field counts as one saved entry, also when its closing
 * brace is missing. See [mustRedact] for which tokens are emptied; other accounts keep theirs.
 * Afterwards any remaining text equal to a known token of a protected account is removed, wherever
 * it stands. Returns [raw] itself when nothing had to change.
 */
export function redactTokens(raw: string, locked: LockedAccount[]): string {
  const spans: [number, number][] = []
  const stack: Frame[] = []
  const finish = (frame: Frame | undefined) => {
    if (frame?.object && frame.tokens.length && mustRedact(frame.fields, locked)) {
      for (const span of frame.tokens) spans.push(span)
    }
  }
  const top = () => stack[stack.length - 1]
  const valueSeen = (value: string | null, span?: [number, number]) => {
    const frame = top()
    if (!frame?.object || !frame.expectValue || frame.key === undefined) return
    frame.fields.set(frame.key, value)
    if (frame.key === 'token' && span && span[1] - span[0] > 1) frame.tokens.push(span)
    frame.key = undefined
    frame.expectValue = false
  }
  let i = 0
  while (i < raw.length) {
    const c = raw[i]
    if (c === '"') {
      let end = i + 1
      while (end < raw.length && raw[end] !== '"') end += raw[end] === '\\' ? 2 : 1
      end = Math.min(end + 1, raw.length)
      const value = decode(raw.slice(i, end))
      const frame = top()
      if (frame?.object && frame.expectValue) valueSeen(value ?? null, [i, end])
      else if (frame?.object) frame.key = value
      i = end
      continue
    }
    if (c === '{' || c === '[') {
      valueSeen(null)
      stack.push({ object: c === '{', fields: new Map(), expectValue: false, tokens: [] })
    } else if (c === '}' || c === ']') {
      finish(stack.pop())
    } else if (c === ':') {
      const frame = top()
      if (frame?.object && frame.key !== undefined) frame.expectValue = true
    } else if (c === ',') {
      const frame = top()
      if (frame) {
        frame.key = undefined
        frame.expectValue = false
      }
    } else if (!/\s/.test(c)) {
      valueSeen(null)
    }
    i++
  }
  while (stack.length) finish(stack.pop())

  let out = raw
  for (const [start, end] of spans.sort((a, b) => b[0] - a[0]))
    out = out.slice(0, start) + '""' + out.slice(end)
  for (const token of locked.flatMap((l) => l.tokens))
    for (const text of new Set([token, JSON.stringify(token).slice(1, -1)]))
      if (text) {
        // A shorter token must never remove part of someone else's token.
        const escaped = text.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
        out = out.replace(new RegExp(`(^|[^a-zA-Z0-9_-])${escaped}(?![a-zA-Z0-9_-])`, 'g'), '$1')
      }
  return out === raw ? raw : out
}
