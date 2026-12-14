import type {
  BaseItemKind,
  ItemSortBy,
  QueryFilters,
  SortOrder,
} from '@jellyfin/sdk/lib/generated-client/models'
import {
  cleanLibraryFilter,
  libraryDescendingByDefault,
  libraryFields,
  libraryItemsQuery,
  libraryKinds,
  libraryLetters,
  libraryQualities,
  libraryRatings,
  librarySorts,
  pruneLibraryFilter,
} from '../generated/player.mjs'

// Library sort and filter rules come from player-core (LibraryRules), the same rules the PC app
// uses. This file only converts between the stored object and the Kotlin bridge.

/** Stored per account and library under `filters.<account>.<library>`; the names must not change. */
export type Filter = {
  sort: ItemSortBy
  desc: boolean
  kind: BaseItemKind | ''
  watched: string
  favorite: boolean
  genre: string
  year: string
  audio: string
  subtitle: string
  tag: string
  rating: string
  quality: string
  letter: string
}
export type FilterField = Exclude<keyof Filter, 'sort' | 'desc'>

export const empty: Filter = {
  sort: 'SortName',
  desc: false,
  kind: '',
  watched: '',
  favorite: false,
  genre: '',
  year: '',
  audio: '',
  subtitle: '',
  tag: '',
  rating: '',
  quality: '',
  letter: '',
}

/** A library's collection type, 'favorites' or 'search'; anything else is a plain folder. */
export type Scope = string | null | undefined

const flat = (value: unknown): unknown[] =>
  value && typeof value === 'object' && !Array.isArray(value) ? Object.entries(value).flat() : []

function object(values: ArrayLike<unknown>): Filter {
  const result: Record<string, unknown> = {}
  for (let i = 0; i + 1 < values.length; i += 2) result[String(values[i])] = values[i + 1]
  return { ...empty, ...result } as Filter
}

/** Any stored or edited value as the grid uses it: unknown, unsuitable or broken parts reset. */
export const clean = (value: unknown, scope: Scope): Filter => object(cleanLibraryFilter(flat(value), scope))

/** [filter] without a genre, tag or language the server no longer lists. Lists that did not load stay. */
export function prune(filter: Filter, options: QueryFilters | undefined): Filter {
  if (!options) return filter
  const values = (
    list: { Id?: string | null; Value?: string | null }[] | null | undefined,
    key: 'Id' | 'Value',
  ) => (list ? list.map((x) => x[key] ?? '').filter(Boolean) : null)
  return object(
    pruneLibraryFilter(
      flat(filter),
      values(options.Genres, 'Id'),
      options.Tags ? options.Tags.filter(Boolean) : null,
      values(options.AudioLanguages, 'Value'),
      values(options.SubtitleLanguages, 'Value'),
    ),
  )
}

export const sorts = (scope: Scope, kind: string) => librarySorts(scope, kind) as ItemSortBy[]
export const kinds = (scope: Scope) => libraryKinds(scope) as BaseItemKind[]
export const fields = (scope: Scope, kind: string) => libraryFields(scope, kind) as FilterField[]
export const qualities = () => libraryQualities()
export const ratings = () => libraryRatings()
export const letters = () => libraryLetters()
export const descendingByDefault = (sort: string) => libraryDescendingByDefault(sort)

/** The `/Items` criteria for the SDK's getItems; unset criteria are undefined. */
export function itemsQuery(filter: Filter, scope: Scope, searching: boolean) {
  const q = libraryItemsQuery(flat(filter), scope, searching)
  const list = <T>(v: ArrayLike<unknown> | null | undefined) =>
    v == null ? undefined : (Array.from(v) as T[])
  return {
    recursive: q.recursive,
    includeItemTypes: list<BaseItemKind>(q.includeItemTypes),
    sortBy: list<ItemSortBy>(q.sortBy),
    sortOrder: list<SortOrder>(q.sortOrder),
    isPlayed: q.isPlayed ?? undefined,
    isFavorite: q.isFavorite ?? undefined,
    genreIds: list<string>(q.genreIds),
    tags: list<string>(q.tags),
    years: list<number>(q.years),
    minCommunityRating: q.minCommunityRating ?? undefined,
    is4K: q.is4K ?? undefined,
    isHd: q.isHd ?? undefined,
    audioLanguages: list<string>(q.audioLanguages),
    subtitleLanguages: list<string>(q.subtitleLanguages),
    nameStartsWith: q.nameStartsWith ?? undefined,
  }
}
