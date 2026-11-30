import { cn } from '@/lib/utils'

/**
 * The small dot that marks where the update hint is (spec 025). It is decoration: the element it
 * sits on says in words that a version is available.
 */
export function UpdateDot({ className }: { className?: string }) {
  return (
    <span
      aria-hidden="true"
      data-testid="update-dot"
      className={cn('size-2 shrink-0 rounded-full bg-primary', className)}
    />
  )
}
