import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useCallback } from 'react'
import { api } from '@/api/client'
import type { components } from '@/api/schema'

export type Update = components['schemas']['Update']

export const UPDATE_KEY = ['update'] as const

async function fetchUpdate(): Promise<Update> {
  const { data, response } = await api.GET('/api/update')
  if (data === undefined) {
    throw new Error(`Unexpected answer ${String(response.status)} to the update request`)
  }
  return data
}

/**
 * The newer version of Wardroom that is available, or `null` (spec 025). It is asked for after
 * login and, with `askAgain`, when the settings page is opened; it is never polled. Without an
 * answer there is no hint.
 */
export function useAvailableVersion(askAgain = false): Update | null {
  const update = useQuery({
    queryKey: UPDATE_KEY,
    queryFn: fetchUpdate,
    retry: false,
    staleTime: Infinity,
    refetchOnMount: askAgain ? 'always' : false,
    refetchOnWindowFocus: false,
    refetchOnReconnect: false,
  })
  return update.data?.availableVersion == null ? null : update.data
}

/** Asks for the available version again, after the setting of the check was saved. */
export function useAskForUpdateAgain() {
  const queryClient = useQueryClient()
  return useCallback(() => queryClient.invalidateQueries({ queryKey: UPDATE_KEY }), [queryClient])
}

/**
 * "Dismiss": hides the hint until a still newer version is released. The backend stores it, so it
 * applies in every browser.
 *
 * @returns whether the backend took it
 */
export function useDismissUpdate() {
  const queryClient = useQueryClient()
  return useCallback(
    async (version: string) => {
      const { response } = await api.POST('/api/update/dismiss', { body: { version } })
      if (!response.ok) {
        return false
      }
      queryClient.setQueryData<Update>(UPDATE_KEY, {})
      return true
    },
    [queryClient],
  )
}
