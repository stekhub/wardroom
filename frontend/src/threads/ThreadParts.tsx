import { CheckCheck, EyeOff } from 'lucide-react'
import { Link } from 'react-router'
import { LabelledIconButton } from '@/components/LabelledIconButton'
import { Button } from '@/components/ui/button'
import { hasUnreadInGroup } from '@/threads/openThread'
import type { Thread } from '@/threads/threadState'

/** "Mark thread as read" and "Ignore thread", the buttons of a thread that is shown. */
export function ThreadActions({
  thread,
  onMarkRead,
  onIgnore,
}: {
  thread: Thread
  onMarkRead: () => void
  onIgnore: () => void
}) {
  return (
    <div className="flex flex-wrap gap-2">
      <LabelledIconButton
        icon={<CheckCheck />}
        label="Mark thread as read"
        disabled={!hasUnreadInGroup(thread)}
        onClick={onMarkRead}
      />
      {!thread.ignored && (
        <LabelledIconButton icon={<EyeOff />} label="Ignore thread" onClick={onIgnore} />
      )}
    </div>
  )
}

/** The notes above a thread that an ignore rule hides in the list (spec 010, 023). */
export function ThreadNotices({
  thread,
  onStopIgnoring,
}: {
  thread: Thread
  onStopIgnoring: () => void
}) {
  const ignoredWord = thread.ignoredWord ?? null
  return (
    <>
      {ignoredWord !== null && (
        <div
          role="status"
          className="mb-4 flex flex-wrap items-center justify-between gap-x-4 gap-y-2 rounded-lg border bg-muted/50 px-3 py-2 text-sm"
        >
          <p className="flex min-w-0 items-center gap-2">
            <EyeOff aria-hidden="true" className="size-4 shrink-0 text-muted-foreground" />
            {/* The word was typed by the owner and is shown as text only. */}
            <span className="min-w-0 break-words">
              Hidden in the list by the ignored word “{ignoredWord}”
            </span>
          </p>
          <Link
            to="/settings/ignored"
            className="rounded-sm font-medium underline underline-offset-4 outline-none focus-visible:ring-2 focus-visible:ring-ring"
          >
            Ignored words
          </Link>
        </div>
      )}
      {thread.ignored && (
        <div
          role="status"
          className="mb-4 flex flex-wrap items-center justify-between gap-x-4 gap-y-2 rounded-lg border bg-muted/50 px-3 py-2 text-sm"
        >
          <p className="flex items-center gap-2">
            <EyeOff aria-hidden="true" className="size-4 shrink-0 text-muted-foreground" />
            You ignore this thread
          </p>
          <Button type="button" variant="outline" size="sm" onClick={onStopIgnoring}>
            Stop ignoring
          </Button>
        </div>
      )}
    </>
  )
}
