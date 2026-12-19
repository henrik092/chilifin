import { useEffect, useState } from 'react'
import { address, read } from './session'
import type { Context } from './contracts'

// Seerr is a separate service. Never pass Jellyfin cookies, passwords or API tokens as parameters.
type User = { id: number; username?: string; displayName?: string }
type Result = {
  id: number
  mediaType: 'movie' | 'tv'
  name?: string
  title?: string
  overview?: string
  seasons?: { seasonNumber: number }[]
  mediaInfo?: { status?: number; status4k?: number }
}
type Binding = { url: string; id: number; name: string }
async function request<T>(url: string, path: string, signal: AbortSignal, body?: object): Promise<T> {
  const response = await fetch(url + '/api/v1/' + path, {
    credentials: 'include',
    redirect: 'error',
    cache: 'no-store',
    signal,
    ...(body
      ? { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) }
      : {}),
  })
  if (!response.ok) throw Error()
  return response.json()
}
export function Discover({ ctx }: { ctx: Context }) {
  const { t } = ctx
  const key = 'seerr.' + ctx.session.key
  const [url, set] = useState(read(key, ''))
  const [query, search] = useState('')
  const [input, edit] = useState(url)
  const [binding, bind] = useState<Binding>()
  const [results, show] = useState<Result[]>([])
  const [detail, select] = useState<Result>()
  const [seasons, choose] = useState<number[]>([])
  const [fourK, quality] = useState(false)
  const [message, tell] = useState('')
  const [busy, wait] = useState(false)
  const [controller] = useState(() => new AbortController())
  useEffect(() => () => controller.abort(), [controller])
  const signal = controller.signal
  const status = [
    t('Unknown', 'Unbekannt'),
    t('Unknown', 'Unbekannt'),
    t('Pending', 'Ausstehend'),
    t('Processing', 'In Bearbeitung'),
    t('Partially available', 'Teilweise verfügbar'),
    t('Available', 'Verfügbar'),
  ]
  const state = Number(fourK ? detail?.mediaInfo?.status4k : detail?.mediaInfo?.status) || 0
  async function run(action: () => Promise<void>) {
    wait(true)
    tell('')
    try {
      await action()
    } catch {
      tell(
        t(
          'Check your Seerr sign-in, permissions and cross-origin access. You can also use the links below.',
          'Prüfe Seerr-Anmeldung, Berechtigungen und Zugriff von dieser Adresse. Alternativ nutze die Links unten.',
        ),
      )
    } finally {
      wait(false)
    }
  }
  async function checked() {
    const me = await request<User>(url, 'auth/me', signal)
    if (!binding || binding.url !== url || me.id !== binding.id) {
      bind(undefined)
      show([])
      select(undefined)
      throw Error()
    }
    return binding
  }
  async function load(term: string) {
    const path = term ? 'search?query=' + encodeURIComponent(term) : 'discover/trending'
    const data = await request<{ results: Result[] }>(url, path, signal)
    show(data.results.filter((i) => ['movie', 'tv'].includes(i.mediaType) && Number.isSafeInteger(i.id)))
    select(undefined)
  }
  async function connect() {
    const me = await request<User>(url, 'auth/me', signal)
    if (!Number.isSafeInteger(me.id)) throw Error()
    const name = me.displayName || me.username || '#' + me.id
    if (
      !confirm(
        t(
          'Use Seerr account {0} · {1} → {2}?',
          'Seerr-Konto verwenden: {0} · {1} → {2}?',
          name,
          url,
          ctx.session.name,
        ),
      )
    )
      return
    bind({ url, id: me.id, name })
    await load('')
  }
  async function send() {
    if (!detail || !binding) return
    const name = detail.title ?? detail.name
    if (
      !confirm(
        t(
          'Send request for {0} · {1} · {2}?',
          'Anfrage senden für {0} · {1} · {2}?',
          name ?? '',
          binding.name,
          url,
        ),
      )
    )
      return
    await checked()
    await request(url, 'request', signal, {
      mediaType: detail.mediaType,
      mediaId: detail.id,
      is4k: fourK,
      ...(detail.mediaType === 'tv' ? { seasons } : {}),
    })
    tell(t('Request submitted', 'Anfrage gesendet'))
    select(undefined)
    show([])
  }
  return (
    <section className="preferences">
      <h1>Seerr</h1>
      <p>
        {t(
          'Sign in to Seerr separately, then connect this tab. The server must allow requests with cookies from this address.',
          'Melde dich in Seerr separat an und verbinde dann diesen Tab. Der Server muss Anfragen mit Cookies von dieser Adresse zulassen.',
        )}
      </p>
      <form
        className="actions"
        onSubmit={(e) => {
          e.preventDefault()
          try {
            const base = address(input).replace(/\/api\/v1$/, '')
            set(base)
            bind(undefined)
            select(undefined)
            show([])
            localStorage.setItem(key, JSON.stringify(base))
          } catch {
            ctx.notify(t('Check address', 'Adresse prüfen'))
          }
        }}
      >
        <input
          aria-label={t('Seerr URL', 'Seerr-URL')}
          type="url"
          required
          placeholder="https://seerr.example.org"
          value={input}
          onChange={(e) => edit(e.target.value)}
        />
        <button disabled={busy}>{t('Save', 'Speichern')}</button>
      </form>
      {message && <p role="status">{message}</p>}
      {url && (
        <>
          <h2>{t('Discover', 'Entdecken')}</h2>
          <div className="actions">
            <a href={url} target="_blank" rel="noreferrer">
              {t('Open Seerr', 'Seerr öffnen')}
            </a>
            <a href={url + '/requests'} target="_blank" rel="noreferrer">
              {t('Requests', 'Anfragen')}
            </a>
            {!binding ? (
              <button disabled={busy} onClick={() => void run(connect)}>
                {t('Connect', 'Verbinden')}
              </button>
            ) : (
              <strong>{binding.name}</strong>
            )}
          </div>
          <form
            className="actions"
            onSubmit={(e) => {
              e.preventDefault()
              if (binding)
                void run(async () => {
                  await checked()
                  await load(query.trim())
                })
              else
                window.open(
                  url + '/search?query=' + encodeURIComponent(query),
                  '_blank',
                  'noopener,noreferrer',
                )
            }}
          >
            <input aria-label="Seerr" value={query} onChange={(e) => search(e.target.value)} />
            <button disabled={busy}>{t('Search', 'Suchen')}</button>
          </form>
          {detail ? (
            <>
              <h2>{detail.title || detail.name}</h2>
              <p>{detail.overview}</p>
              <label className="actions">
                <input type="checkbox" checked={fourK} onChange={(e) => quality(e.target.checked)} />
                4K · {status[state] ?? status[0]}
              </label>
              <div className="actions">
                {detail.seasons?.map(({ seasonNumber: n }) => (
                  <button
                    key={n}
                    className={seasons.includes(n) ? 'primary' : ''}
                    onClick={() =>
                      choose((old) => (old.includes(n) ? old.filter((i) => i !== n) : [...old, n]))
                    }
                  >
                    {t('Season {0}', 'Staffel {0}', n)}
                  </button>
                ))}
              </div>
              <div className="actions">
                <button
                  disabled={
                    busy || [2, 3, 5].includes(state) || (detail.mediaType === 'tv' && !seasons.length)
                  }
                  onClick={() => void run(send)}
                >
                  {t('Request', 'Anfragen')}
                </button>
                <button onClick={() => select(undefined)}>{t('Back', 'Zurück')}</button>
              </div>
            </>
          ) : (
            results.map((item) => (
              <div key={item.mediaType + item.id} className="setting">
                {item.title || item.name}
                <button
                  disabled={busy}
                  onClick={() =>
                    void run(async () => {
                      await checked()
                      const data = await request<Result>(url, item.mediaType + '/' + item.id, signal)
                      select({ ...data, mediaType: item.mediaType, id: item.id })
                      choose([])
                      quality(false)
                    })
                  }
                >
                  {t('Details', 'Details')}
                </button>
              </div>
            ))
          )}
        </>
      )}
    </section>
  )
}
