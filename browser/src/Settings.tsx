import { useMemo, useState } from 'react'
import { getSystemApi } from '@jellyfin/sdk/lib/utils/api/system-api'
import { Check, LogOut, Users } from 'lucide-react'
import { version } from '../package.json'
import type { Context, Settings as Preferences } from './contracts'
import { colors, type Color, type useTheme } from './theme'
import { approveQuickConnect, isProtected, problem, protect } from './session'
import {
  bitrateChoicesMbps,
  languageCodes,
  playerChoices,
  playerDefault,
  rebind,
  shortcutActions,
} from './generated/player.mjs'
import type { usePlaybackSync } from './playbackSync'
import { CaptionSettings } from './CaptionSettings'
import { resolutionOptions } from './player/quality'

declare const __CHILIFIN_BUILD__: string
const build = __CHILIFIN_BUILD__
const revision = build.slice(build.lastIndexOf('-') + 1, build.lastIndexOf('-') + 9)

export function Settings({
  ctx,
  theme,
  profile,
  switchUser,
  logout,
}: {
  ctx: Context
  theme: ReturnType<typeof useTheme>
  profile: ReturnType<typeof usePlaybackSync>
  switchUser: () => void
  logout: () => void
}) {
  const { t, session, update, settings: s, notify } = ctx
  const [message, setMessage] = useState('')
  const [code, setCode] = useState('')
  const [pinOn, setPinOn] = useState(() => isProtected(session))
  const [pinRemoval, confirmPinRemoval] = useState(false)
  async function savePin(pin: string) {
    try {
      await protect(session, pin)
      setPinOn(!!pin)
      notify(pin ? t('Saved', 'Gespeichert') : t('PIN removed', 'PIN entfernt'))
      return true
    } catch (e) {
      setPinOn(isProtected(session))
      const p = problem(e)
      notify(
        p === 'changed'
          ? t(
              'The account was changed in another tab. Nothing was saved.',
              'Das Konto wurde in einem anderen Tab geändert. Es wurde nichts gespeichert.',
            )
          : p === 'pin-format'
            ? t('A PIN has 4–12 digits', 'Eine PIN hat 4–12 Ziffern')
            : t('Could not save PIN', 'PIN konnte nicht gespeichert werden'),
      )
      return false
    }
  }
  const languages = useMemo(() => {
    const names = new Intl.DisplayNames(s.language, { type: 'language' })
    const codes = new Set(languageCodes())
    // Jellyfin also supports languages that exist only as ISO 639-2 codes.
    for (const active of [s.audio, s.subtitle]) {
      if (active && active !== 'any' && active !== 'original') codes.add(active)
    }
    const labels = [...codes].map((code) => [code, names.of(code) ?? code])
    return Object.fromEntries(labels.sort((a, b) => a[1].localeCompare(b[1], s.language)))
  }, [s.language, s.audio, s.subtitle])
  const langs = {
    '': t('Server default', 'Serverstandard'),
    any: t('Any language', 'Beliebige Sprache'),
    ...languages,
  }
  const segmentModes = {
    ask: t('Show button', 'Taste zeigen'),
    auto: t('Automatically', 'Automatisch'),
    off: t('Off', 'Aus'),
  }
  const secondsChoices = (key: string, zero = t('Immediately', 'Sofort')) =>
    Object.fromEntries(playerChoices(key).map((n) => [n, n ? n + ' s' : zero]))
  const limits = Object.fromEntries(
    [0, ...bitrateChoicesMbps()].map((n) => [n * 1e6, n ? n + ' Mbit/s' : t('Automatic', 'Automatisch')]),
  )
  function choice(k: keyof Preferences, title: string, values: Record<string, string>) {
    return (
      <label className="setting">
        {title}
        <select
          value={String(s[k])}
          onChange={(e) =>
            update({ [k]: typeof s[k] === 'number' ? Number(e.target.value) : e.target.value })
          }
        >
          {Object.entries(values).map(([v, label]) => (
            <option key={v} value={v}>
              {label}
            </option>
          ))}
        </select>
      </label>
    )
  }
  async function feedback() {
    try {
      const text = [
        'ChiliFin feedback',
        `clientInfo=ChiliFin Browser ${version}`,
        'page=Browser',
        'user=' + session.name.replace(/[\r\n]/g, ' '),
        '=== message ===',
        message,
      ].join('\n')
      await getSystemApi(session.api).logFile({
        body: new File([text], 'feedback.txt', { type: 'text/plain' }),
      })
      setMessage('')
      notify(t('Feedback sent', 'Feedback gesendet'))
    } catch {
      notify(t('Could not send feedback', 'Feedback konnte nicht gesendet werden'))
    }
  }
  return (
    <section className="preferences">
      <h1>{t('Settings', 'Einstellungen')}</h1>
      <div className="setting">
        <div>
          <strong>{session.name}</strong>
          <small>{session.server}</small>
        </div>
        <div className="actions">
          <button onClick={switchUser}>
            <Users />
            {t('Switch account', 'Konto wechseln')}
          </button>
          <button onClick={logout}>
            <LogOut />
            {t('Sign out', 'Abmelden')}
          </button>
        </div>
      </div>
      <details>
        <summary>{t('Local PIN', 'Lokale PIN')}</summary>
        <p>
          {pinOn
            ? t(
                'This sign-in is protected with a PIN. Enter a new PIN to change it. Downloads stay readable on this device.',
                'Diese Anmeldung ist mit einer PIN geschützt. Gib eine neue PIN ein, um sie zu ändern. Downloads bleiben auf diesem Gerät lesbar.',
              )
            : t(
                'Protect the saved sign-in with 4–12 digits. Downloads stay readable on this device.',
                'Gespeicherte Anmeldung mit 4–12 Ziffern schützen. Downloads bleiben auf diesem Gerät lesbar.',
              )}
        </p>
        <form
          className="actions"
          onSubmit={async (e) => {
            e.preventDefault()
            const form = e.currentTarget
            const values = new FormData(form)
            if (values.get('pin') !== values.get('repeat')) {
              notify(t('PINs do not match', 'PINs stimmen nicht überein'))
              return
            }
            confirmPinRemoval(false)
            if (await savePin(String(values.get('pin')))) form.reset()
          }}
        >
          <input
            autoComplete="new-password"
            type="password"
            name="pin"
            aria-label="PIN"
            inputMode="numeric"
            pattern="[0-9]{4,12}"
            placeholder="PIN"
            required
          />
          <input
            autoComplete="new-password"
            type="password"
            name="repeat"
            aria-label={t('Repeat PIN', 'PIN wiederholen')}
            inputMode="numeric"
            placeholder={t('Repeat PIN', 'PIN wiederholen')}
            required
          />
          <button>{t('Save PIN', 'PIN speichern')}</button>
        </form>
        {pinOn && (
          <div className="actions">
            {pinRemoval ? (
              <>
                <span>
                  {t(
                    'Remove the PIN? The sign-in is then saved without protection.',
                    'PIN entfernen? Die Anmeldung ist dann ungeschützt gespeichert.',
                  )}
                </span>
                <button
                  onClick={async () => {
                    confirmPinRemoval(false)
                    await savePin('')
                  }}
                >
                  {t('Remove PIN', 'PIN entfernen')}
                </button>
                <button onClick={() => confirmPinRemoval(false)}>{t('Keep PIN', 'PIN behalten')}</button>
              </>
            ) : (
              <button onClick={() => confirmPinRemoval(true)}>{t('Remove PIN…', 'PIN entfernen…')}</button>
            )}
          </div>
        )}
      </details>
      <details>
        <summary>Quick Connect</summary>
        <p>
          {t(
            'Only enter a code shown on a device you control.',
            'Gib nur einen Code von deinem eigenen Gerät ein.',
          )}
        </p>
        <form
          className="actions"
          onSubmit={async (e) => {
            e.preventDefault()
            try {
              // Not through the session's client: a 401 for disabled Quick Connect must not sign out.
              await approveQuickConnect(session, code)
              setCode('')
              notify(t('Device approved', 'Gerät freigegeben'))
            } catch (e) {
              const p = problem(e)
              notify(
                p === 'quick-connect-disabled'
                  ? t(
                      'Quick Connect is disabled on the server',
                      'Quick Connect ist auf dem Server deaktiviert',
                    )
                  : p === 'quick-connect-code'
                    ? t('Unknown or expired code', 'Unbekannter oder abgelaufener Code')
                    : t('Approval failed', 'Freigabe fehlgeschlagen'),
              )
            }
          }}
        >
          <input
            required
            inputMode="numeric"
            pattern="[0-9]{6}"
            aria-label="Code"
            placeholder="Code"
            value={code}
            onChange={(e) => setCode(e.target.value)}
          />
          <button>{t('Approve device', 'Gerät freigeben')}</button>
        </form>
      </details>
      <h2>{t('Appearance', 'Darstellung')}</h2>
      {choice('language', t('Language', 'Sprache'), { en: 'English', de: 'Deutsch' })}
      <h3>{t('Account color theme', 'Farbschema des Kontos')}</h3>
      <div className="palette">
        {(Object.keys(colors) as Color[]).map((name) => {
          const [accent, on, , en, de] = colors[name]
          return (
            <button key={name} onClick={() => void theme.select(name)} aria-pressed={name === theme.name}>
              <span style={{ background: '#' + accent, color: '#' + on }}>
                {theme.name === name && <Check size={18} />}
              </span>
              {t(en, de)}
            </button>
          )
        })}
      </div>
      {theme.pending && <small>{t('Waiting to sync', 'Abgleich ausstehend')}</small>}
      <h2>{t('Playback', 'Wiedergabe')}</h2>
      <small aria-live="polite">
        {profile.failed
          ? t('Sync failed. Will retry.', 'Abgleich fehlgeschlagen. Neuer Versuch folgt.')
          : profile.pending
            ? t('Waiting to sync', 'Abgleich ausstehend')
            : t(
                'Shared with your other ChiliFin players on this account.',
                'Gilt für alle ChiliFin-Player mit diesem Konto.',
              )}
      </small>
      {choice('back', t('Skip backward', 'Zurückspringen'), secondsChoices('back'))}
      {choice('forward', t('Skip forward', 'Vorspringen'), secondsChoices('forward'))}
      {choice(
        'resumeBack',
        t('Skip back on resume', 'Beim Fortsetzen zurückspringen'),
        secondsChoices('resumeBack', t('Off', 'Aus')),
      )}
      {s.resumeBack > 0 &&
        choice(
          'minPause',
          t('Minimum pause', 'Mindestdauer der Pause'),
          secondsChoices('minPause', t('Always', 'Immer')),
        )}
      {choice('nextWhen', t('Show the next episode', 'Nächste Folge anzeigen'), {
        end: t('At the end', 'Am Ende der Folge'),
        credits: t('During the credits', 'Während des Abspanns'),
        never: t('Never', 'Nie'),
      })}
      <label className="setting">
        {t('Autoplay next episode', 'Nächste Folge automatisch starten')}
        <input
          type="checkbox"
          checked={s.autoplay}
          onChange={(e) => update({ autoplay: e.target.checked })}
        />
      </label>
      {s.autoplay && (
        <>
          {choice('delay', t('Countdown', 'Countdown'), secondsChoices('delay'))}
          {choice(
            'still',
            t('Still watching?', 'Schaust du noch?'),
            Object.fromEntries(
              playerChoices('still').map((n) => [
                n,
                n ? t('After ' + n + ' episodes', 'Nach ' + n + ' Folgen') : t('Off', 'Aus'),
              ]),
            ),
          )}
        </>
      )}
      <h3>{t('Skip segments', 'Segmente überspringen')}</h3>
      {choice('skip', 'Intro', segmentModes)}
      {choice('outro', t('Credits', 'Abspann'), segmentModes)}
      {choice('recap', t('Recap', 'Rückblick'), segmentModes)}
      {choice('preview', t('Preview', 'Vorschau'), segmentModes)}
      {choice('commercial', t('Commercial', 'Werbung'), segmentModes)}
      {[s.skip, s.outro, s.recap, s.preview, s.commercial].includes('ask') &&
        choice('intro', t('Show skip button for', 'Überspringen anzeigen für'), secondsChoices('intro'))}
      <h3>{t('Preferred tracks', 'Bevorzugte Spuren')}</h3>
      {choice('audio', t('Audio language', 'Tonsprache'), { ...langs, original: 'Original' })}
      {choice('subtitles', t('Subtitles', 'Untertitel'), {
        auto: t('Server default', 'Serverstandard'),
        default: t('Default and forced tracks', 'Standard und erzwungene Spuren'),
        smart: t('Smart', 'Intelligent'),
        off: t('Off', 'Aus'),
        forced: t('Forced only', 'Nur erzwungene'),
        always: t('Always', 'Immer'),
      })}
      {choice('subtitle', t('Subtitle language', 'Untertitelsprache'), langs)}
      <KeyboardSettings ctx={ctx} />
      <h2>{t('On this device', 'Auf diesem Gerät')}</h2>
      {choice('quality', t('Quality limit', 'Qualitätsgrenze'), limits)}
      {choice('mobileQuality', t('On detected cellular networks', 'Bei erkanntem Mobilfunk'), limits)}
      {choice('maxResolution', t('Maximum resolution', 'Maximale Auflösung'), resolutionOptions(t))}
      <CaptionSettings ctx={ctx} />
      <h2>Feedback</h2>
      <small title={build}>
        ChiliFin Browser {version} · {revision}
      </small>
      <textarea
        rows={4}
        maxLength={10000}
        placeholder={t(
          'Message to the Jellyfin server. No passwords.',
          'Nachricht an den Jellyfin-Server. Keine Passwörter.',
        )}
        value={message}
        onChange={(e) => setMessage(e.target.value)}
      />
      <button disabled={!message.trim()} onClick={() => void feedback()}>
        {t('Send feedback', 'Feedback senden')}
      </button>
    </section>
  )
}

function KeyboardSettings({ ctx }: { ctx: Context }) {
  const {
    t,
    settings: { shortcuts },
    update,
  } = ctx
  const labels: Record<string, string> = {
    toggle: t('Play or pause', 'Wiedergabe oder Pause'),
    back: t('Seek backward', 'Zurückspulen'),
    forward: t('Seek forward', 'Vorspulen'),
    mute: t('Mute', 'Stummschalten'),
    fullscreen: t('Fullscreen', 'Vollbild'),
    skip: t('Skip segment', 'Segment überspringen'),
    next: t('Next item', 'Nächster Titel'),
    previous: t('Previous item', 'Vorheriger Titel'),
  }
  const defaults = playerDefault('shortcuts')
  return (
    <details className="keyboard-settings">
      <summary>{t('Keyboard shortcuts', 'Tastenkürzel')}</summary>
      <small>
        {t(
          'Space plays or pauses. Use ← → to seek, PgUp/PgDn for chapters, ↑ ↓ for volume and Esc to go back. Choosing a letter in use swaps the two shortcuts.',
          'Leertaste für Start und Pause, ← → zum Spulen, Bild↑/Bild↓ für Kapitel, ↑ ↓ für die Lautstärke und Esc für Zurück. Bei einer belegten Taste tauschen die beiden Kürzel die Plätze.',
        )}
      </small>
      {shortcutActions().map((action, index) => (
        <label key={action} className="setting">
          {labels[action]}
          <select
            value={shortcuts[index]}
            onChange={(e) => update({ shortcuts: rebind(shortcuts, action, e.target.value) })}
          >
            {[...'abcdefghijklmnopqrstuvwxyz'].map((letter) => (
              <option key={letter} value={letter}>
                {letter.toUpperCase()}
              </option>
            ))}
          </select>
        </label>
      ))}
      <button disabled={shortcuts === defaults} onClick={() => update({ shortcuts: defaults })}>
        {t('Reset shortcuts', 'Tastenkürzel zurücksetzen')}
      </button>
    </details>
  )
}
