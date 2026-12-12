import axios from 'axios'
import { Api } from '@jellyfin/sdk'
import { version } from '../package.json'
import type { AuthenticationResult } from '@jellyfin/sdk/lib/generated-client/models'
import type { Session } from './contracts'

export function address(input: string) {
  const url = new URL(input.trim())
  if (!['http:', 'https:'].includes(url.protocol) || url.username || url.password || url.search || url.hash)
    throw Error()
  return url.href.replace(/\/+$/, '')
}
export function client(server: string, device = crypto.randomUUID() as string, token = '') {
  return new Api(
    address(server),
    { name: 'ChiliFin Browser', version },
    { name: 'Web browser', id: device, languages: [...navigator.languages] },
    token,
    // Let the browser supply its own user agent. Axios fetch otherwise adds a CORS header in Firefox.
    axios.create({ timeout: 20000, headers: { 'User-Agent': false } }),
  )
}
export function read<T>(key: string, fallback: T): T {
  try {
    return JSON.parse(localStorage.getItem(key) ?? 'null') ?? fallback
  } catch {
    return fallback
  }
}
export type Account = Omit<Session, 'api'> & {
  device: string
  token: string
  lock?: { salt: number[]; iv: number[]; cipher: number[] }
}
const encoder = new TextEncoder()
async function derive(pin: string, salt: number[]) {
  const base = await crypto.subtle.importKey('raw', encoder.encode(pin), 'PBKDF2', false, ['deriveKey'])
  return crypto.subtle.deriveKey(
    { name: 'PBKDF2', salt: new Uint8Array(salt), iterations: 600000, hash: 'SHA-256' },
    base,
    { name: 'AES-GCM', length: 256 },
    false,
    ['encrypt', 'decrypt'],
  )
}
export async function protect(session: Session, pin: string) {
  const a = accounts().find((a) => a.key === session.key && a.device === session.api.deviceInfo.id)
  if (!a) throw Error()
  const token = session.api.accessToken
  if (pin) {
    const salt = Array.from(crypto.getRandomValues(new Uint8Array(16)))
    const iv = crypto.getRandomValues(new Uint8Array(12))
    const bytes = await crypto.subtle.encrypt(
      { name: 'AES-GCM', iv, additionalData: encoder.encode(a.key) },
      await derive(pin, salt),
      encoder.encode(token),
    )
    a.lock = { salt, iv: Array.from(iv), cipher: Array.from(new Uint8Array(bytes)) }
  } else delete a.lock
  if (!accounts().some((old) => old.device === a.device)) throw Error()
  remember({ ...a, token })
}
export async function unlock(a: Account, pin: string) {
  if (!a.lock) return a
  const { iv, cipher, salt } = a.lock
  const bytes = await crypto.subtle.decrypt(
    { name: 'AES-GCM', iv: new Uint8Array(iv), additionalData: encoder.encode(a.key) },
    await derive(pin, salt),
    new Uint8Array(cipher),
  )
  if (!accounts().some((old) => old.device === a.device)) throw Error()
  return { ...a, token: new TextDecoder().decode(bytes) }
}
const accountsKey = 'chili.accounts'
export const accounts = () => read<Account[]>(accountsKey, [])
export const activeAccount = () =>
  accounts().find((a) => !a.lock && a.key === localStorage.getItem('chili.active'))
export function account(api: Api, result: AuthenticationResult): Account {
  const { User, AccessToken } = result
  if (!User?.Id || !AccessToken) throw Error()
  return {
    name: User.Name ?? '',
    server: api.basePath,
    userId: User.Id,
    key: JSON.stringify([api.basePath, result.ServerId, User.Id]),
    device: api.deviceInfo.id,
    token: AccessToken,
    canDownload: User.Policy?.EnableContentDownloading === true,
  }
}
export function remember(a: Account) {
  localStorage.setItem(
    accountsKey,
    JSON.stringify([...accounts().filter((old) => old.key !== a.key), a.lock ? { ...a, token: '' } : a]),
  )
  localStorage.setItem('chili.active', a.key)
}
export function forget(a: Account) {
  localStorage.setItem(accountsKey, JSON.stringify(accounts().filter((old) => old.device !== a.device)))
  if (localStorage.getItem('chili.active') === a.key) localStorage.removeItem('chili.active')
}
export function connect(a: Account, onExpired: () => void): Session {
  const api = client(a.server, a.device, a.token)
  api.axiosInstance.interceptors.response.use(undefined, (error) => {
    if (error.response?.status === 401) onExpired()
    return Promise.reject(error)
  })
  return { api, name: a.name, server: a.server, userId: a.userId, key: a.key, canDownload: a.canDownload }
}
