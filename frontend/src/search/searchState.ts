import { type InfiniteData, useInfiniteQuery } from '@tanstack/react-query'
import { matchPath, useLocation, useSearchParams } from 'react-router'
import { api } from '@/api/client'
import { problemFieldErrors, problemMessage, UNEXPECTED_ERROR } from '@/api/problem'
import type { components } from '@/api/schema'
import { RequestFailure } from '@/threads/threadState'

export type SearchResult = components['schemas']['SearchResult']
export type SearchResultPage = components['schemas']['SearchResultPage']

/** A query has at most this many characters (spec 016). */
export const MAX_QUERY_LENGTH = 200

/** The address of the results page for a query, in one group or, without a group, in all. */
export function searchAddress(query: string, groupId: number | null = null): string {
  const parameters = new URLSearchParams({ q: query })
  if (groupId !== null) {
    parameters.set('group', String(groupId))
  }
  return `/search?${parameters.toString()}`
}

/** The group ID in a part of an address; `null` when it is not a number of a group. */
function groupIdOf(text: string | null | undefined): number | null {
  const groupId = Number(text)
  return text !== null && text !== undefined && Number.isInteger(groupId) && groupId > 0
    ? groupId
    : null
}

/**
 * Where a search from the current page searches.
 *
 * @property groupId the group of the page; `null` for all groups
 * @property results whether the page is the results page
 */
export interface SearchPlace {
  groupId: number | null
  results: boolean
}

/**
 * The place the search field of the current page searches: the group of a page of a group, and on
 * the results page what was searched. `null` on the pages without a search field.
 */
export function useSearchPlace(): SearchPlace | null {
  const { pathname } = useLocation()
  const [searchParams] = useSearchParams()
  if (pathname === '/search') {
    return { groupId: groupIdOf(searchParams.get('group')), results: true }
  }
  const groupId = groupIdOf(matchPath('/groups/:groupId/*', pathname)?.params.groupId)
  return groupId === null ? null : { groupId, results: false }
}

/** The group of the address of the results page; `null` for a search of all groups. */
export function useSearchedGroupId(): number | null {
  const [searchParams] = useSearchParams()
  return groupIdOf(searchParams.get('group'))
}

async function fetchResults(
  query: string,
  groupId: number | null,
  cursor?: string,
): Promise<SearchResultPage> {
  const { data, error, response } = await api.GET('/api/search', {
    params: { query: { q: query, groupId: groupId ?? undefined, cursor } },
  })
  if (data === undefined) {
    const fieldErrors = problemFieldErrors(error)
    throw new RequestFailure(
      // The backend says what is wrong with the query; that is what the owner needs to read.
      fieldErrors[0]?.message ?? problemMessage(error, UNEXPECTED_ERROR),
      response.status,
      fieldErrors.map((fieldError) => fieldError.field),
    )
  }
  return data
}

/**
 * The results of a search, page by page (spec 016). The results of a query are asked for again
 * when the page is opened anew, because what is cached changes while the owner reads.
 */
export function useSearchResults(query: string, groupId: number | null) {
  return useInfiniteQuery<
    SearchResultPage,
    RequestFailure,
    InfiniteData<SearchResultPage>,
    readonly unknown[],
    string | undefined
  >({
    queryKey: ['search', query, groupId],
    queryFn: ({ pageParam }) => fetchResults(query, groupId, pageParam),
    initialPageParam: undefined,
    getNextPageParam: (lastPage) => lastPage.nextCursor ?? undefined,
    enabled: query.trim() !== '',
    // Going back from a thread shows the results as they were left.
    staleTime: 5 * 60_000,
    retry: false,
    refetchOnWindowFocus: false,
    refetchOnReconnect: false,
  })
}
