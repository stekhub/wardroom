import { useQuery } from '@tanstack/react-query'
import { api } from '@/api/client'
import type { components } from '@/api/schema'

export type About = components['schemas']['About']

const ABOUT_KEY = ['about'] as const

async function fetchAbout(): Promise<About> {
  const { data, response } = await api.GET('/api/about')
  if (data === undefined) {
    throw new Error(`Unexpected answer ${String(response.status)} to the about request`)
  }
  return data
}

/** The version of Wardroom and whether it runs as the Windows app. Neither changes while it runs. */
export function useAbout() {
  return useQuery({ queryKey: ABOUT_KEY, queryFn: fetchAbout, retry: false, staleTime: Infinity })
}
