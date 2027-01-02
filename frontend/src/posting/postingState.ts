import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useCallback } from 'react'
import { z } from 'zod'
import { api } from '@/api/client'
import { problemFieldErrors, problemMessage, UNEXPECTED_ERROR } from '@/api/problem'
import type { components } from '@/api/schema'

export type PostingIdentity = components['schemas']['PostingIdentity']
/** What the owner wrote. The Message-ID belongs to an attempt to send it. */
export type ArticleDraft = Omit<components['schemas']['ArticleDraft'], 'messageId' | 'retry'>
export type PostedArticle = components['schemas']['PostedArticle']

/** Why the server did not take an article (spec 009, "Sending and errors"). */
export const SERVER_FAILURES = [
  'POSTING_NOT_ALLOWED',
  'AUTH_REQUIRED',
  'POSTING_FAILED',
  'UNREACHABLE',
] as const
export type ServerFailure = (typeof SERVER_FAILURES)[number]

/** A post that did not go through. */
export interface PostingFailure {
  /** Set when the server was asked and did not take the article; trying again can help then. */
  serverFailure: ServerFailure | null
  /** The message of the server, or of the backend. */
  message: string
  /**
   * Set when it is not known whether the server has the article: its Message-ID. Sending the same
   * article with it again cannot create a second one.
   */
  unknownMessageId: string | null
  /** The fields of the draft the backend names as invalid, each with its rule. */
  fields: { field: string; message: string }[]
}

const EMAIL_CHANGED =
  'Your email address was changed after the last attempt, which may have been sent. "Send" sends this text as a new post.'

const serverFailure = z.object({ type: z.enum(SERVER_FAILURES) })

function identityKey(serverId: number) {
  return ['posting-identity', serverId] as const
}

async function fetchIdentity(serverId: number): Promise<PostingIdentity> {
  const { data, response } = await api.GET('/api/servers/{serverId}/identity', {
    params: { path: { serverId } },
  })
  if (data === undefined) {
    throw new Error(`Unexpected answer ${String(response.status)} to the identity request`)
  }
  return data
}

/** Whether the owner has set the name and the email address to post with. */
export function identityIsSet(identity: PostingIdentity): boolean {
  return (identity.name ?? null) !== null && (identity.email ?? null) !== null
}

/** The posting identity of a server. Its fields are `null` until the owner has set one. */
export function usePostingIdentity(serverId: number | undefined) {
  return useQuery({
    queryKey: identityKey(serverId ?? 0),
    queryFn: () => fetchIdentity(serverId ?? 0),
    enabled: serverId !== undefined,
    staleTime: Infinity,
    retry: false,
  })
}

/** Stores the posting identity and puts the stored one in place of the loaded one. */
export function useSaveIdentity(serverId: number) {
  const queryClient = useQueryClient()
  return useCallback(
    async (
      identity: PostingIdentity,
    ): Promise<{ fields: { field: string; message: string }[]; message: string } | null> => {
      const { data, error, response } = await api.PUT('/api/servers/{serverId}/identity', {
        params: { path: { serverId } },
        body: identity,
      })
      if (data === undefined) {
        // An ended session is handled by the API client.
        return response.status === 401
          ? { fields: [], message: '' }
          : { fields: problemFieldErrors(error), message: problemMessage(error, UNEXPECTED_ERROR) }
      }
      queryClient.setQueryData(identityKey(serverId), data)
      return null
    },
    [queryClient, serverId],
  )
}

/**
 * Posts a new discussion or a reply. The Message-ID is known before the article is sent, so the
 * same article can be sent again when no answer arrives (spec 009, "Sending and errors").
 *
 * @param earlierMessageId the `unknownMessageId` of an attempt to send exactly this draft, or
 *                         `null` for an article that was not sent before
 * @returns the posted article, or why it was not posted
 */
export async function postArticle(
  groupId: number,
  draft: ArticleDraft,
  earlierMessageId: string | null,
): Promise<{ posted: PostedArticle } | { failure: PostingFailure }> {
  let messageId = earlierMessageId
  if (messageId === null) {
    const created = await api.POST('/api/groups/{groupId}/message-ids', {
      params: { path: { groupId } },
    })
    if (created.data === undefined) {
      // Nothing was sent yet.
      return {
        failure: {
          serverFailure: null,
          message: problemMessage(created.error, UNEXPECTED_ERROR),
          unknownMessageId: null,
          fields: [],
        },
      }
    }
    messageId = created.data.messageId
  }
  const { data, error, response } = await api.POST('/api/groups/{groupId}/articles', {
    params: { path: { groupId } },
    body: { ...draft, messageId, retry: earlierMessageId !== null },
  })
  if (data !== undefined) {
    return { posted: data }
  }
  const refused = serverFailure.safeParse(error)
  const fields = problemFieldErrors(error)
  const emailChanged = fields.some(({ field }) => field === 'messageId')
  let unknownMessageId: string | null = null
  if (refused.success ? refused.data.type === 'UNREACHABLE' : response.status >= 500) {
    unknownMessageId = messageId
  } else if (!refused.success && !emailChanged) {
    // Wardroom did not ask the server, for example because the session has ended. What became of
    // the attempt before is as unknown as it was.
    unknownMessageId = earlierMessageId
  }
  return {
    failure: {
      serverFailure: refused.success ? refused.data.type : null,
      // The owner does not see the Message-ID, so a rule about it is no help.
      message: emailChanged ? EMAIL_CHANGED : problemMessage(error, UNEXPECTED_ERROR),
      unknownMessageId,
      fields: fields.filter(({ field }) => field !== 'messageId'),
    },
  }
}
