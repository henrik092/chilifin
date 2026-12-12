import { useState } from 'react'
import { getAuthenticationApi } from '@jellyfin/sdk/lib/utils/api/authentication-api'
import { getSystemApi } from '@jellyfin/sdk/lib/utils/api/system-api'
import { Check, LogOut, Users } from 'lucide-react'
import { version } from '../package.json'
import type { Context, Settings as Preferences } from './contracts'
import { colors, type Color, type useTheme } from './theme'
import { protect } from './session'

export function Settings({
  ctx,
  theme,
  switchUser,
  logout,
}: {
  ctx: Context
  theme: ReturnType<typeof useTheme>
  switchUser: () => void
  logout: () => void
}) {
  const { t, session, update, settings: s, notify } = ctx
  const [message, setMessage] = useState('')
  const [code, setCode] = useState('')
  const langs = {
    '': t('Server default', 'Serverstandard'),
    de: 'Deutsch',
    en: 'English',
    ja: '日本語',
    ko: '한국어',
    fr: 'Français',
    es: 'Español',
    it: 'Italiano',
    zh: '中文',
    ru: 'Русский',
    pt: 'Português',
  }
  const limits = Object.fromEntries(
    [0, 1, 2, 4, 8, 12, 20, 40, 80].map((n) => [n * 1e6, n ? n + ' Mbit/s' : t('Automatic', 'Automatisch')]),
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
          {t(
            'Protect the saved sign-in with 4–12 digits. Leave blank to remove the PIN. Downloads stay readable on this device.',
            'Gespeicherte Anmeldung mit 4–12 Ziffern schützen. Zum Entfernen der PIN leer lassen. Downloads bleiben auf diesem Gerät lesbar.',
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
            try {
              await protect(session, String(values.get('pin')))
              form.reset()
              notify(t('Saved', 'Gespeichert'))
            } catch {
              notify(t('Could not save PIN', 'PIN konnte nicht gespeichert werden'))
            }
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
          />
          <input
            autoComplete="new-password"
            type="password"
            name="repeat"
            aria-label={t('Repeat PIN', 'PIN wiederholen')}
            inputMode="numeric"
            placeholder={t('Repeat PIN', 'PIN wiederholen')}
          />
          <button>{t('Save PIN', 'PIN speichern')}</button>
        </form>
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
              const res = await getAuthenticationApi(session.api).authorizeQuickConnect({
                code,
                userId: session.userId,
              })
              if (!res.data) throw Error()
              setCode('')
              notify(t('Device approved', 'Gerät freigegeben'))
            } catch {
              notify(t('Approval failed', 'Freigabe fehlgeschlagen'))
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
      {choice('quality', t('Quality limit', 'Qualitätsgrenze'), limits)}
      {choice('mobileQuality', t('On detected cellular networks', 'Bei erkanntem Mobilfunk'), limits)}
      <label className="setting">
        {t('Autoplay next episode', 'Nächste Folge automatisch starten')}
        <input
          type="checkbox"
          checked={s.autoplay}
          onChange={(e) => update({ autoplay: e.target.checked })}
        />
      </label>
      {s.autoplay &&
        choice('still', t('Still watching?', 'Schaust du noch?'), {
          0: t('Off', 'Aus'),
          2: t('After 2 episodes', 'Nach 2 Folgen'),
          3: t('After 3 episodes', 'Nach 3 Folgen'),
          5: t('After 5 episodes', 'Nach 5 Folgen'),
        })}
      {choice('skip', t('Skip segments', 'Segmente überspringen'), {
        ask: t('Show button', 'Taste zeigen'),
        auto: t('Automatically', 'Automatisch'),
        off: t('Off', 'Aus'),
      })}
      {s.skip === 'ask' &&
        choice(
          'intro',
          t('Show skip button for', 'Überspringen anzeigen für'),
          Object.fromEntries(Array.from({ length: 13 }, (_, i) => [i + 3, i + 3 + ' s'])),
        )}
      {choice('audio', t('Audio language', 'Tonsprache'), { ...langs, original: 'Original' })}
      {choice('subtitles', t('Subtitles', 'Untertitel'), {
        auto: t('Automatic', 'Automatisch'),
        off: t('Off', 'Aus'),
        forced: t('Forced only', 'Nur erzwungene'),
        always: t('Always', 'Immer'),
      })}
      {choice('subtitle', t('Subtitle language', 'Untertitelsprache'), langs)}
      {choice('captionSize', t('Text size', 'Textgröße'), {
        75: '75%',
        100: '100%',
        125: '125%',
        150: '150%',
        200: '200%',
      })}
      <label className="setting">
        {t('Text color', 'Textfarbe')}
        <input
          type="color"
          value={s.captionColor}
          onChange={(e) => update({ captionColor: e.target.value })}
        />
      </label>
      <h2>Feedback</h2>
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
