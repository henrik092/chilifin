import { useEffect, useId, useMemo, useState } from 'react'
import { LoaderCircle } from 'lucide-react'
import type { Context } from '../contracts'
import { subtitleSearchCode } from '../generated/player.mjs'
import { trackName } from './model'
import {
  canDownload,
  canSearch,
  searchLanguages,
  type RemoteSubtitle,
  type SearchUi,
  type SubtitleSearchController,
} from '../subtitleSearch'
import './subtitleSearch.css'

type T = Context['t']

/** Status text of the search, or undefined when the list speaks for itself. */
export function searchStatus(ui: SearchUi, t: T, language: string): string | undefined {
  switch (ui.problem) {
    case 'permission':
      return t('Could not check the account permission.', 'Die Kontorechte konnten nicht geprüft werden.')
    case 'search':
      return t(
        'Search failed. Check the subtitle provider on the server.',
        'Suche fehlgeschlagen. Untertitelanbieter auf dem Server prüfen.',
      )
    case 'download':
      return t(
        'The server could not add this subtitle. Playback goes on unchanged.',
        'Der Server konnte diesen Untertitel nicht hinzufügen. Die Wiedergabe läuft unverändert weiter.',
      )
    case 'notVisible':
      return t(
        'The server is still adding the subtitle. It appears in the list the next time playback starts.',
        'Der Server fügt den Untertitel noch hinzu. Er erscheint beim nächsten Start in der Liste.',
      )
    case 'titleChanged':
      return t(
        'Added, but another title or version is playing now.',
        'Hinzugefügt, aber inzwischen läuft ein anderer Titel oder eine andere Version.',
      )
  }
  const name = trackName(ui.added, language, t('New subtitle', 'Neuer Untertitel'))
  switch (ui.phase) {
    case 'searching':
      return t('Searching…', 'Suche läuft …')
    case 'downloading':
      return t(
        'The server adds the subtitle. This can take a few seconds.',
        'Der Server fügt den Untertitel hinzu. Das kann einige Sekunden dauern.',
      )
    case 'switching':
      return t('Added: {0}. Switching on…', 'Hinzugefügt: {0}. Wird eingeschaltet …', name)
    case 'done':
      if (ui.switched === 'on')
        return ui.burned
          ? t(
              '{0} is on. The server burns it into the picture.',
              '{0} ist eingeschaltet. Der Server brennt ihn ins Bild ein.',
              name,
            )
          : t('{0} is on.', '{0} ist eingeschaltet.', name)
      if (ui.switched === 'off')
        return t(
          '{0} was added but is not on. Choose it in the subtitle list.',
          '{0} wurde hinzugefügt, ist aber nicht eingeschaltet. Wähle ihn in der Untertitelliste.',
          name,
        )
      return t(
        '{0} was added. It is offered the next time playback starts.',
        '{0} wurde hinzugefügt. Er steht beim nächsten Start zur Auswahl.',
        name,
      )
    case 'results':
      return ui.results.length ? undefined : t('No results', 'Keine Treffer')
  }
  return undefined
}

function resultMeta(result: RemoteSubtitle, t: T): string {
  return [
    result.provider,
    result.language,
    result.format?.toUpperCase(),
    result.hashMatch && t('matches the file', 'passt zur Datei'),
    result.forced && t('forced', 'erzwungen'),
    result.hearingImpaired && t('hearing impaired', 'für Hörgeschädigte'),
    result.machineTranslated && t('machine translated', 'maschinell übersetzt'),
  ]
    .filter(Boolean)
    .join(' · ')
}

/**
 * The subtitle search in the player's subtitle menu. Search and download start only on the
 * viewer's click; the player keeps running meanwhile.
 */
export function SubtitleSearchPanel({
  ctx,
  controller,
  ui,
  initialLanguage,
  interact,
}: {
  ctx: Context
  controller: SubtitleSearchController
  ui: SearchUi
  initialLanguage: string
  interact: () => void
}) {
  const { t } = ctx
  const locale = ctx.settings.language
  const suggestions = useId()
  const labels = useMemo(() => searchLanguages(locale), [locale])
  const [typed, setTyped] = useState<string>()
  useEffect(() => {
    controller.open(initialLanguage)
    return () => controller.close()
    // Opened once per showing of the panel; the language stays the viewer's choice.
  }, [controller])
  const status = searchStatus(ui, t, locale)
  const busy = ui.phase === 'searching' || ui.phase === 'downloading' || ui.phase === 'switching'
  // A code the server would not understand never searches in the previous language.
  const validTyped = typed === undefined || !!subtitleSearchCode(typed)

  if (ui.permission === 'unknown' || ui.permission === 'checking')
    return (
      <p role="status" className="player-search-status">
        <LoaderCircle aria-hidden="true" size={16} className="player-spinner" />
        {t('Checking account permission…', 'Kontorechte werden geprüft …')}
      </p>
    )
  if (ui.permission === 'denied')
    return (
      <p role="status">
        {t(
          'This account may not add subtitles. An administrator can allow subtitle management in Jellyfin.',
          'Dieses Konto darf keine Untertitel hinzufügen. Ein Administrator kann die Untertitelverwaltung in Jellyfin erlauben.',
        )}
      </p>
    )
  if (ui.permission === 'failed')
    return (
      <>
        <p role="alert">{status}</p>
        <button
          type="button"
          className="player-option"
          onClick={() => {
            interact()
            controller.checkPermission()
          }}
        >
          {t('Try again', 'Erneut versuchen')}
        </button>
      </>
    )
  return (
    <div className="player-subtitle-search">
      <form
        className="player-search-form"
        onSubmit={(event) => {
          event.preventDefault()
          interact()
          if (!validTyped) return
          if (typed !== undefined) controller.setLanguage(typed)
          setTyped(undefined)
          controller.search()
        }}
      >
        <input
          aria-label={t('Language code', 'Sprachcode')}
          pattern="[a-zA-Z]{2,3}"
          list={suggestions}
          required
          value={typed ?? ui.language}
          disabled={busy}
          onChange={(event) => {
            const value = event.target.value
            setTyped(value)
            controller.setLanguage(value)
          }}
        />
        <datalist id={suggestions}>
          {labels.map(({ code, name }) => (
            <option key={code} value={code} label={name} />
          ))}
        </datalist>
        <button type="submit" className="player-primary" disabled={!canSearch(ui) || !validTyped}>
          {t('Search', 'Suchen')}
        </button>
      </form>
      {ui.results.map((result) => (
        <button
          type="button"
          key={result.id}
          className="player-option player-search-result"
          aria-pressed={ui.selectedId === result.id}
          disabled={ui.phase !== 'results'}
          onClick={() => {
            interact()
            controller.select(result.id)
          }}
        >
          <span>{result.name ?? t('Subtitle', 'Untertitel')}</span>
          <span className="player-option-meta">{resultMeta(result, t)}</span>
        </button>
      ))}
      {ui.results.length > 0 && (
        <button
          type="button"
          className="player-primary"
          disabled={!canDownload(ui)}
          onClick={() => {
            interact()
            controller.download()
          }}
        >
          {t('Add and switch on', 'Hinzufügen und einschalten')}
        </button>
      )}
      {status && (
        <p role={ui.problem ? 'alert' : 'status'} className="player-search-status">
          {busy && <LoaderCircle aria-hidden="true" size={16} className="player-spinner" />}
          {status}
        </p>
      )}
      {ui.phase === 'results' && ui.results.length > 0 && (
        <p className="player-option-meta">
          {t(
            'The subtitle is saved on the server for everyone who can see this title.',
            'Der Untertitel wird auf dem Server für alle gespeichert, die diesen Titel sehen.',
          )}
        </p>
      )}
    </div>
  )
}
