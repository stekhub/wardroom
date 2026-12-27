import type { ReactNode } from 'react'
import { Link } from 'react-router'
import { AuthorIcon } from '@/articles/AuthorIcon'
import { cn } from '@/lib/utils'
import { Time } from '@/threads/Time'
import { authorName } from '@/threads/times'

interface ArticleCardProps {
  /** Where the card leads: the thread page at this article. */
  to: string
  subject: string | null | undefined
  author: string | null | undefined
  authorKey: string | null | undefined
  /** The group of the article; `null` when every card of the list has the same group. */
  groupName: string | null
  date: number | null | undefined
  unread: boolean
  /** The excerpt, or nothing when the article has no cached text. */
  children?: ReactNode
}

/**
 * One article in a list of single articles, as the search results (spec 016) and the newest
 * articles (spec 021). The whole card opens its thread at that article. Subject, author, group and
 * excerpt are untrusted and shown as text only.
 */
export function ArticleCard({
  to,
  subject,
  author,
  authorKey,
  groupName,
  date,
  unread,
  children,
}: ArticleCardProps) {
  return (
    <article className="relative rounded-xl border bg-card p-4 transition-shadow duration-150 focus-within:shadow-md hover:shadow-md motion-reduce:transition-none">
      <h2 className={cn('text-base leading-snug', unread ? 'font-bold' : 'font-medium')}>
        <Link
          to={to}
          className="rounded-sm break-words outline-none after:absolute after:inset-0 after:rounded-xl focus-visible:after:ring-2 focus-visible:after:ring-ring"
        >
          {subject ?? '(no subject)'}
        </Link>
        {unread && <span className="sr-only"> (unread)</span>}
      </h2>
      <p className="mt-1.5 flex flex-wrap items-center gap-x-1.5 gap-y-1 text-sm text-muted-foreground">
        <AuthorIcon authorKey={authorKey ?? null} size="small" />
        <span className="max-w-64 truncate text-foreground">{authorName(author)}</span>
        <span aria-hidden="true">·</span>
        {groupName !== null && (
          <>
            <span className="break-all">{groupName}</span>
            <span aria-hidden="true">·</span>
          </>
        )}
        <Time millis={date} />
      </p>
      {children !== undefined && children !== null && (
        <p className="mt-2 line-clamp-3 text-sm break-words text-muted-foreground">{children}</p>
      )}
    </article>
  )
}
