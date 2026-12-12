import { useState } from 'react'
import { getSubtitleApi } from '@jellyfin/sdk/lib/utils/api/subtitle-api'
import type { RemoteSubtitleInfo } from '@jellyfin/sdk/lib/generated-client/models'
import type { Context } from '../contracts'

export function SubtitleSearch({ ctx, itemId }: { ctx: Context; itemId: string }) {
  const { t } = ctx
  const [language, choose] = useState(ctx.settings.language === 'de' ? 'ger' : 'eng')
  const [results, show] = useState<RemoteSubtitleInfo[]>()
  const [busy, wait] = useState(false)
  const client = getSubtitleApi(ctx.session.api)
  async function run(subtitleId?: string) {
    wait(true)
    try {
      if (subtitleId) {
        if (
          !confirm(
            t(
              'Add this subtitle to the Jellyfin library?',
              'Diesen Untertitel zur Jellyfin-Bibliothek hinzufügen?',
            ),
          )
        )
          return
        await client.downloadRemoteSubtitles({ itemId, subtitleId })
        ctx.notify(t('Subtitle added', 'Untertitel hinzugefügt'))
        ctx.refresh()
      } else show((await client.searchRemoteSubtitles({ itemId, language })).data)
    } catch {
      ctx.notify(
        t('Check subtitle provider and account permissions.', 'Untertitelanbieter und Kontorechte prüfen.'),
      )
    } finally {
      wait(false)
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
          pattern="[a-z]{3}"
          required
          value={language}
          onChange={(e) => choose(e.target.value)}
        />
        <button disabled={busy}>{t('Search', 'Suchen')}</button>
      </form>
      {results?.map((r) => (
        <div className="setting" key={r.Id}>
          {r.Name} · {r.ProviderName}
          <button disabled={busy || !r.Id} onClick={() => void run(r.Id!)}>
            {t('Add', 'Hinzufügen')}
          </button>
        </div>
      ))}
      {results?.length === 0 && <p>{t('No results', 'Keine Treffer')}</p>}
    </details>
  )
}
