import {
  Component,
  lazy,
  Suspense,
  use,
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
  type CSSProperties,
  type ReactNode,
} from 'react'
import { createRoot } from 'react-dom/client'
import {
  ArrowLeft,
  Compass,
  Download,
  Heart,
  History,
  House,
  LibraryBig,
  Menu,
  MonitorSmartphone,
  Search,
  Settings2,
  UserRound,
  X,
} from 'lucide-react'
import {
  type Account,
  accounts,
  activeAccount,
  connect,
  disconnect,
  expire as expireAccount,
  leave,
  read,
  signOut,
} from './session'
import { dictionary, initialLanguage, translator } from './language'
import { ChooseLanguage } from './LanguagePicker'
import { Login } from './Login'
import { Home, ShelfPage } from './Home'
import { useTheme } from './theme'
import { usePlaybackSync } from './playbackSync'
import { useProfileLanguages } from './profileLanguages'
import { playbackChanges, playbackPreferences } from './preferences'
import { confirmedProgress, localPoint, pending, reconcile, resumeSeconds, sampleClock } from './progress'
import { Receiver } from './receiver'
const Discover = lazy(() => import('./Discover').then((m) => ({ default: m.Discover })))
const Settings = lazy(() => import('./Settings').then((m) => ({ default: m.Settings })))
const Downloads = lazy(() => import('./downloads').then((m) => ({ default: m.Downloads })))
const Catalog = lazy(() => import('./catalog').then((m) => ({ default: m.Catalog })))
const Remote = lazy(() => import('./remote').then((m) => ({ default: m.Remote })))
const Player = lazy(() => import('./player').then((m) => ({ default: m.Player })))
import type { Context, Play, PlaybackPreferences, Route, Session, Settings as Preferences } from './contracts'
// Remote, Settings, Downloads and Discover use these styles too, in this order.
import './catalog/catalog.css'
import './style.css'

const deviceDefaults: Omit<Preferences, keyof PlaybackPreferences | 'language'> = {
  quality: 0,
  mobileQuality: 4000000,
  maxResolution: 0,
  volume: 1,
  speed: 1,
  captionSize: 100,
  captionColor: '#ffffff',
  captionBold: false,
  captionItalic: false,
  captionEdge: 'auto',
  captionBackground: -1,
  hidden: [],
}
const home: Route = { page: 'home' }
// A page or the player is loaded on first use. Without this, a failed load (old tab after an
// update, no network) would remove the whole app.
class LoadBoundary extends Component<{ fallback: ReactNode; children: ReactNode }, { failed: boolean }> {
  state = { failed: false }
  static getDerivedStateFromError() {
    return { failed: true }
  }
  render() {
    return this.state.failed ? this.props.fallback : this.props.children
  }
}
function startup() {
  let existing = false
  try {
    // Older versions saved accounts before they had an explicit language choice.
    existing = localStorage.getItem('chili.accounts') !== null
  } catch {
    // Sign-in reports unavailable account storage separately.
  }
  return initialLanguage(read('chili.language', null), navigator.language, existing)
}

function App() {
  const [{ language, firstRun }, change] = useState(startup)
  const [temporary, warn] = useState(false)
  const pending = dictionary(language)
  const texts = pending && use(pending)
  const t = useMemo(() => translator(language, texts), [language, texts])
  useEffect(() => {
    document.documentElement.lang = language
    document.documentElement.dir = language === 'ar' || language === 'he' ? 'rtl' : 'ltr'
  }, [language])
  const setLanguage = useCallback((next: string) => {
    try {
      localStorage.setItem('chili.language', JSON.stringify(next))
      warn(false)
    } catch {
      warn(true)
    }
    change({ language: next, firstRun: false })
  }, [])
  if (firstRun)
    return (
      <ChooseLanguage
        t={t}
        language={language}
        select={(tag) => change({ language: tag, firstRun: true })}
        next={() => setLanguage(language)}
      />
    )
  return (
    <>
      {temporary && (
        <p role="alert">
          {t(
            'Could not save the language in this browser.',
            'Die Sprache konnte in diesem Browser nicht gespeichert werden.',
          )}
        </p>
      )}
      <SessionView language={language} setLanguage={setLanguage} t={t} />
    </>
  )
}

type LanguageProps = { language: string; setLanguage: (tag: string) => void; t: Context['t'] }

function SessionView({ language, setLanguage, t }: LanguageProps) {
  const [active, set] = useState<Account | undefined>(activeAccount)
  const [expired, expire] = useState(false)
  const session = useMemo(
    () =>
      active &&
      connect(active, () => {
        // Only called while this session is open: a late 401 after a switch or sign-out is ignored.
        expire(expireAccount(active))
        set((current) => (current === active ? undefined : current))
      }),
    [active],
  )
  // Close the old session before another one opens, so its late answers change nothing.
  const switchTo = useCallback(
    (next: Account | undefined) => {
      if (session) disconnect(session)
      set(next)
    },
    [session],
  )
  useEffect(() => {
    function storage(e: StorageEvent) {
      // Another tab signed this sign-in out, removed it or signed in again as the same account.
      if (
        (e.key === null || e.key === 'chili.accounts') &&
        active &&
        !accounts().some((a) => a.key === active.key && a.device === active.device)
      )
        switchTo(undefined)
    }
    window.addEventListener('storage', storage)
    return () => window.removeEventListener('storage', storage)
  }, [active, switchTo])
  if (!session || !active)
    return (
      <Login
        language={language}
        setLanguage={setLanguage}
        t={t}
        expired={expired}
        enter={(a) => {
          expire(false)
          switchTo(a)
        }}
      />
    )
  return (
    <Shell
      key={session.key}
      session={session}
      t={t}
      language={language}
      setLanguage={setLanguage}
      exit={(logout) => {
        // Throws before anything changes if the sign-out cannot be saved.
        if (logout) void signOut(active)
        else leave(active)
        switchTo(undefined)
      }}
    />
  )
}
function Shell({
  session,
  exit,
  language,
  setLanguage,
  t,
}: LanguageProps & {
  session: Session
  exit: (logout: boolean) => void
}) {
  const key = 'options.' + session.key
  const [local, configure] = useState<Partial<Preferences>>(() => read(key, {}) ?? {})
  const profile = usePlaybackSync(session)
  const profileLanguages = useProfileLanguages(session)
  const settings = useMemo<Preferences>(
    () => ({
      ...deviceDefaults,
      ...local,
      ...playbackPreferences(local, profile.values),
      profileLanguages,
      language,
    }),
    [local, profile.values, profileLanguages, language],
  )
  const [route, show] = useState<Route>(() => (navigator.onLine ? home : { page: 'downloads' }))
  const [menu, open] = useState(false)
  const [player, setPlayer] = useState<Play>()
  const [revision, bump] = useState(0)
  const [notice, notify] = useState('')
  const [online, network] = useState(navigator.onLine)
  const theme = useTheme(session)
  const refresh = useCallback(() => bump((n) => n + 1), [])
  const playerOpen = useRef(false)
  // Playback is always the last visit. Keep the queue and track choices in this session only.
  const lastPlay = useRef<Play | undefined>(undefined)
  // The control that opened the player. Saved before the shell turns inert and drops the focus.
  const playerOpener = useRef<HTMLElement | null>(null)
  const stateKey = useRef(crypto.randomUUID())
  const update = useCallback(
    (patch: Partial<Preferences>) => {
      if (patch.language) setLanguage(patch.language)
      const changes = playbackChanges(patch)
      if (Object.keys(changes).length) profile.select(changes)
      const devicePatch = Object.fromEntries(
        Object.entries(patch).filter(([field]) => field !== 'language' && !Object.hasOwn(changes, field)),
      )
      const resetSeries = changes.audio !== undefined && changes.audio !== settings.audio
      if (!resetSeries && !Object.keys(devicePatch).length) return
      configure((old) => {
        const value = { ...old, ...devicePatch }
        if (resetSeries) delete value.seriesAudio
        localStorage.setItem(key, JSON.stringify(value))
        return value
      })
    },
    [key, setLanguage, profile.select, settings.audio],
  )
  const go = useCallback((next: Route) => {
    open(false)
    if (playerOpen.current) return
    if (JSON.stringify(history.state?.route) !== JSON.stringify(next)) {
      lastPlay.current = undefined
      history.pushState({ route: next, key: stateKey.current, back: true }, '')
      show(next)
    }
    window.scrollTo(0, 0)
  }, [])
  const play = useCallback(
    (request: Play) => {
      if (!playerOpen.current) {
        const focused = document.activeElement
        playerOpener.current = focused instanceof HTMLElement && focused !== document.body ? focused : null
        if (!history.state?.player)
          history.pushState({ player: true, key: stateKey.current, route: history.state?.route ?? home }, '')
      }
      lastPlay.current = request
      playerOpen.current = true
      setPlayer({
        ...request,
        seconds: request.seconds ?? resumeSeconds(session, request.item, request.offline),
      })
    },
    [session],
  )
  const close = useCallback(() => {
    if (playerOpen.current) history.back()
  }, [])
  useEffect(() => {
    history.replaceState({ key: stateKey.current, route }, '')
    function pop(e: PopStateEvent) {
      if (playerOpen.current) {
        playerOpen.current = false
        setPlayer(undefined)
        void reconcile(session).then(refresh)
      }
      open(false)
      if (e.state?.key !== stateKey.current || !e.state.route) {
        history.replaceState({ key: stateKey.current, route: home }, '')
        show(home)
        return
      }
      show(e.state.route)
      const request = lastPlay.current
      if (e.state.player && request) {
        // Forward has already selected the player entry. Reuse it instead of pushing another.
        const point = request.item.Id ? localPoint(session, request.item.Id) : null
        play({ ...request, unattended: 1, seconds: point ? point.ticks / 1e7 : request.seconds })
      }
    }
    window.addEventListener('popstate', pop)
    return () => {
      window.removeEventListener('popstate', pop)
      window.dispatchEvent(new CustomEvent('chili-abort-downloads', { detail: session.key }))
    }
  }, [session, refresh, play])
  useEffect(() => {
    const sync = () => {
      network(navigator.onLine)
      if (navigator.onLine && !document.hidden && !playerOpen.current) {
        void sampleClock(session)
        void reconcile(session).then(refresh)
      }
    }
    const warning = () => notify(t('Sync pending. Will retry.', 'Abgleich ausstehend. Neuer Versuch folgt.'))
    const timer = setInterval(() => {
      if (pending(session).length) sync()
    }, 30000)
    window.addEventListener('online', sync)
    window.addEventListener('offline', sync)
    window.addEventListener('chili-sync-error', warning)
    document.addEventListener('visibilitychange', sync)
    if (pending(session).length) sync()
    else if (navigator.onLine) void sampleClock(session)
    return () => {
      clearInterval(timer)
      window.removeEventListener('online', sync)
      window.removeEventListener('offline', sync)
      window.removeEventListener('chili-sync-error', warning)
      document.removeEventListener('visibilitychange', sync)
    }
  }, [session, language, refresh, t])
  useEffect(() => {
    if (route.page !== 'home' && route.page !== 'shelf') return
    // A tab can become visible before the other tab's stop request reaches Jellyfin.
    let timer: ReturnType<typeof setTimeout>
    const changed = (event: StorageEvent) => {
      if (!confirmedProgress(session, event)) return
      clearTimeout(timer)
      timer = setTimeout(() => {
        if (!document.hidden && navigator.onLine && !playerOpen.current) refresh()
      }, 150)
    }
    window.addEventListener('storage', changed)
    return () => {
      window.removeEventListener('storage', changed)
      clearTimeout(timer)
    }
  }, [session, route.page, refresh])
  useEffect(() => {
    // Runs after the shell is no longer inert, so the opener can take the focus again.
    if (player) return
    const opener = playerOpener.current
    playerOpener.current = null
    const focused = document.activeElement
    if (opener?.isConnected && (!focused || focused === document.body)) opener.focus({ preventScroll: true })
  }, [player])
  useEffect(() => {
    if (!notice) return
    const timer = setTimeout(() => notify(''), 4500)
    return () => clearTimeout(timer)
  }, [notice])
  useEffect(() => {
    function keydown(e: KeyboardEvent) {
      if (
        player ||
        e.defaultPrevented ||
        e.altKey ||
        e.ctrlKey ||
        e.metaKey ||
        document.querySelector('dialog[open]')
      )
        return
      if (e.key === 'Escape') {
        if (menu) open(false)
        else if (history.state?.back) history.back()
      }
      if ((e.target as Element)?.closest('input,textarea,select')) return
      if (e.key === '/') {
        e.preventDefault()
        go({ page: 'search' })
      }
      const vertical = (e.target as Element).closest('.shelf-list')
      const forward = document.documentElement.dir === 'rtl' ? 'ArrowLeft' : 'ArrowRight'
      if (
        vertical
          ? e.key === 'ArrowDown' || e.key === 'ArrowUp'
          : e.key === 'ArrowRight' || e.key === 'ArrowLeft'
      ) {
        const el =
          (e.target as Element).closest('.media-tile') ?? (e.target as Element).closest('.media-card')
        const sibling =
          e.key === forward || e.key === 'ArrowDown' ? el?.nextElementSibling : el?.previousElementSibling
        const next = sibling?.matches('.media-card') ? sibling : sibling?.querySelector('.media-card')
        if (next instanceof HTMLElement) {
          e.preventDefault()
          next.focus()
        }
      }
    }
    window.addEventListener('keydown', keydown)
    return () => window.removeEventListener('keydown', keydown)
  }, [menu, player, go])
  const ctx = useMemo<Context>(
    () => ({ session, t, settings, route, revision, refresh, go, play, notify, update }),
    [session, t, settings, route, revision, refresh, go, play, update],
  )
  const links = [
    ['home', House, t('Home', 'Start')],
    ['search', Search, t('Search', 'Suche')],
    ['libraries', LibraryBig, t('Libraries', 'Bibliotheken')],
    ['favorites', Heart, t('Favorites', 'Favoriten')],
    ['history', History, t('History', 'Verlauf')],
    ['downloads', Download, t('Downloads', 'Downloads')],
    ['remote', MonitorSmartphone, t('Remote', 'Fernsteuerung')],
    ['discover', Compass, 'Seerr'],
    ['settings', Settings2, t('Settings', 'Einstellungen')],
  ] as const
  const nav = links.map(([page, Icon, label]) => (
    <button
      key={page}
      className={page === route.page ? 'current' : ''}
      aria-current={page === route.page ? 'page' : undefined}
      onClick={() => go({ page })}
    >
      <Icon />
      {label}
    </button>
  ))
  return (
    <div className="app" style={theme.style as CSSProperties}>
      <Receiver ctx={ctx} />
      <div inert={!!player} className="shell">
        <aside className="rail">
          <div className="brand">
            <img width="42" src="/icon.svg" alt="" />
            ChiliFin
          </div>
          <nav>{nav}</nav>
        </aside>
        <div className="content">
          <header className="bar">
            {history.state?.back ? (
              <button aria-label={t('Back', 'Zurück')} onClick={() => history.back()}>
                <ArrowLeft />
              </button>
            ) : (
              <button className="mobile-brand" onClick={() => go(home)}>
                <img width="35" alt="" src="/icon.svg" />
                ChiliFin
              </button>
            )}
            <button className="search-link" onClick={() => go({ page: 'search' })}>
              <Search size={19} />
              {t('Search', 'Suche')}
              <kbd>/</kbd>
            </button>
            {!online && <button onClick={() => go({ page: 'downloads' })}>{t('Offline', 'Offline')}</button>}
            <button
              className="who"
              aria-label={t('Account', 'Konto')}
              onClick={() => go({ page: 'settings' })}
            >
              <UserRound />
              <span>{session.name}</span>
            </button>
          </header>
          <main>
            <LoadBoundary
              key={route.page}
              fallback={
                <div role="alert">
                  <p>{t('This page could not be loaded.', 'Diese Seite konnte nicht geladen werden.')}</p>
                  <button onClick={() => location.reload()}>{t('Reload', 'Neu laden')}</button>
                </div>
              }
            >
              <Suspense fallback={<p role="status">{t('Loading…', 'Laden…')}</p>}>
                {route.page === 'shelf' ? (
                  <ShelfPage ctx={ctx} />
                ) : route.page === 'home' ? (
                  <Home ctx={ctx} />
                ) : route.page === 'settings' ? (
                  <Settings
                    ctx={ctx}
                    theme={theme}
                    profile={profile}
                    switchUser={() => exit(false)}
                    logout={() => {
                      if (
                        confirm(
                          t(
                            'Sign out? Downloads remain on this device for your next sign-in.',
                            'Abmelden? Downloads bleiben bis zur nächsten Anmeldung auf dem Gerät.',
                          ),
                        )
                      )
                        try {
                          exit(true)
                        } catch {
                          notify(
                            t(
                              'Could not sign out in this browser. You are still signed in.',
                              'Abmelden in diesem Browser fehlgeschlagen. Du bist weiterhin angemeldet.',
                            ),
                          )
                        }
                    }}
                  />
                ) : route.page === 'downloads' ? (
                  <Downloads ctx={ctx} />
                ) : route.page === 'remote' ? (
                  <Remote ctx={ctx} />
                ) : route.page === 'discover' ? (
                  <Discover ctx={ctx} />
                ) : (
                  <Catalog key={JSON.stringify(route)} ctx={ctx} />
                )}
              </Suspense>
            </LoadBoundary>
          </main>
        </div>
        <nav className="dock">
          {nav.slice(0, 3)}
          <button aria-expanded={menu} onClick={() => open(!menu)}>
            {menu ? <X /> : <Menu />}
            {t('More', 'Mehr')}
          </button>
        </nav>
        {menu && (
          <div className="shade" onClick={() => open(false)}>
            <nav>{nav.slice(3)}</nav>
          </div>
        )}
      </div>
      {player && (
        <LoadBoundary
          fallback={
            <div className="toast" role="alert">
              {t('The player could not be loaded.', 'Der Player konnte nicht geladen werden.')}{' '}
              <button onClick={() => location.reload()}>{t('Reload', 'Neu laden')}</button>{' '}
              <button onClick={close}>{t('Close', 'Schließen')}</button>
            </div>
          }
        >
          <Suspense fallback={<div className="toast">{t('Loading…', 'Laden…')}</div>}>
            <Player ctx={ctx} request={player} close={close} />
          </Suspense>
        </LoadBoundary>
      )}
      {notice && (
        <div className="toast" role="status">
          {notice}
        </div>
      )}
    </div>
  )
}
// Keep the release identity in the entry script even when Settings loads on demand.
declare const __CHILIFIN_BUILD__: string
document.documentElement.dataset.build = __CHILIFIN_BUILD__
createRoot(document.getElementById('root')!).render(
  <Suspense fallback={<div className="entrance">ChiliFin</div>}>
    <App />
  </Suspense>,
)
if (import.meta.env.PROD && 'serviceWorker' in navigator) void navigator.serviceWorker.register('/sw.js')
