import { type InfiniteData, useInfiniteQuery } from '@tanstack/react-query'
import { api } from '@/api/client'
import { problemMessage, UNEXPECTED_ERROR } from '@/api/problem'
import type { components } from '@/api/schema'
import { LIST_KEPT_MILLIS, RequestFailure } from '@/threads/threadState'

export type NewestArticle = components['schemas']['NewestArticle']
export type NewestArticlePage = components['schemas']['NewestArticlePage']

async function fetchNewest(cursor?: string): Promise<NewestArticlePage> {
  const { data, error, response } = await api.GET('/api/newest', {
    params: { query: { cursor } },
  })
  if (data === undefined) {
    throw new RequestFailure(problemMessage(error, UNEXPECTED_ERROR), response.status)
  }
  return data
}

/**
 * The newest articles of all subscribed groups, page by page (spec 021). The list is asked for
 * again each time the page is opened, because it is there to show what is new. Until the answer
 * comes, the list is shown as it was left, so going back from a thread keeps its place.
 */
export function useNewestArticles() {
  return useInfiniteQuery<
    NewestArticlePage,
    RequestFailure,
    InfiniteData<NewestArticlePage>,
    readonly unknown[],
    string | undefined
  >({
    queryKey: ['newest'],
    queryFn: ({ pageParam }) => fetchNewest(pageParam),
    initialPageParam: undefined,
    getNextPageParam: (lastPage) => lastPage.nextCursor ?? undefined,
    staleTime: 0,
    refetchOnMount: 'always',
    gcTime: LIST_KEPT_MILLIS,
    retry: false,
    refetchOnWindowFocus: false,
    refetchOnReconnect: false,
  })
}
