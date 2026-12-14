import { useEffect, useId, useMemo, useRef, useState } from 'react'
import { subtitleSearchCode } from '../generated/player.mjs'
import type { Context } from '../contracts'
import {
  SubtitleNotVisible,
  initialSearchLanguage,
  remoteSubtitleSource,
  searchLanguages,
  type RemoteSubtitle,
} from '../subtitleSearch'

export function SubtitleSearch({
  ctx,
  itemId,
  sourceId,
}: {
  ctx: Context
  itemId: string
  sourceId?: string
}) {
  const { t } = ctx
  const locale = ctx.settings.language
  const suggestions = useId()
  const labels = useMemo(() => searchLanguages(locale), [locale])
  const [edited, choose] = useState<string>()
  const language = edited ?? initialSearchLanguage(ctx.settings)
  const code = subtitleSearchCode(language)
  const [results, show] = useState<RemoteSubtitle[]>()
  const [busy, wait] = useState(false)
  // Search shared with the player; a late answer for an older search is dropped.
  const sessionRef = useRef(ctx.session)
  sessionRef.current = ctx.session
  const source = useMemo(() => remoteSubtitleSource(() => sessionRef.current), [])
  const job = useRef<AbortController>(undefined)
  useEffect(() => () => job.current?.abort(), [])
  async function run(subtitle?: RemoteSubtitle) {
    if (busy || !code) return
    job.current?.abort()
    const current = new AbortController()
    job.current = current
    wait(true)
    try {
      if (subtitle) {
        if (
          !confirm(
            t(
              'Add this subtitle to the Jellyfin library?',
              'Diesen Untertitel zur Jellyfin-Bibliothek hinzufügen?',
            ),
          )
        )
          return
        await source.download({ itemId, sourceId }, subtitle, current.signal)
        if (current.signal.aborted) return
        show(undefined)
        ctx.notify(t('Subtitle added', 'Untertitel hinzugefügt'))
        ctx.refresh()
      } else {
        choose(code)
        show(undefined)
        const found = await source.search({ itemId, sourceId }, code, current.signal)
        if (!current.signal.aborted) show(found)
      }
    } catch (error) {
      if (current.signal.aborted) return
      if (error instanceof SubtitleNotVisible) {
        ctx.notify(
          t('Jellyfin has not listed the subtitle yet.', 'Jellyfin zeigt den Untertitel noch nicht an.'),
        )
        return
      }
      ctx.notify(
        t('Check subtitle provider and account permissions.', 'Untertitelanbieter und Kontorechte prüfen.'),
      )
    } finally {
      if (job.current === current) wait(false)
    }
  }
  return (
    <details>
      <summary>{t('Find subtitles', 'Untertitel suchen')}</summary>
      <form
        className="actions"
        onSubmit={(e) => {
          e.preventDefault()
          void run()
        }}
      >
        <input
          aria-label={t('Language code', 'Sprachcode')}
          pattern="[a-zA-Z]{2,3}"
          list={suggestions}
          required
          value={language}
          disabled={busy}
          onChange={(e) => {
            choose(e.target.value)
            show(undefined)
          }}
        />
        <datalist id={suggestions}>
          {labels.map(({ code, name }) => (
            <option key={code} value={code} label={name} />
          ))}
        </datalist>
        <button disabled={busy || !code}>{t('Search', 'Suchen')}</button>
      </form>
      {results?.map((r) => (
        <div className="setting" key={r.id}>
          {[r.name, r.provider, r.hashMatch && t('matches the file', 'passt zur Datei')]
            .filter(Boolean)
            .join(' · ')}
          <button disabled={busy} onClick={() => void run(r)}>
            {t('Add', 'Hinzufügen')}
          </button>
        </div>
      ))}
      {results?.length === 0 && <p>{t('No results', 'Keine Treffer')}</p>}
    </details>
  )
}
