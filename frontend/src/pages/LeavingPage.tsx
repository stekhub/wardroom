import { useNavigate, useSearchParams } from 'react-router'
import { Continue, TargetAddress, TargetDomain } from '@/articles/LeavingDialog'
import { openableUrl } from '@/articles/textRules'
import { Button } from '@/components/ui/button'
import { MAIN_CONTENT_ID } from '@/shell/pageFocus'
import { SkipLink } from '@/shell/SkipLink'

/**
 * The page a link in an article leads to when it is opened in a new tab or window (spec 007,
 * "Leaving Wardroom"); a plain click asks in a dialog instead. It shows where the link goes and
 * opens the target only after a click.
 *
 * Anyone can build a link to this page with any target, so nothing in its address is trusted: the
 * target is checked again, shown as text only and never opened by itself.
 */
export function LeavingPage() {
  const [searchParameters] = useSearchParams()
  const navigate = useNavigate()
  const address = searchParameters.get('url') ?? ''
  const target = openableUrl(address)

  const stay = () => {
    window.close()
    // A browser closes only tabs that a page has opened; in any other tab this leads to the start page.
    void navigate('/')
  }

  return (
    <main
      id={MAIN_CONTENT_ID}
      tabIndex={-1}
      className="flex min-h-page items-center justify-center bg-muted/40 p-6 outline-none"
    >
      <SkipLink />
      <div className="w-full max-w-lg space-y-4 rounded-xl border border-border bg-background p-6 shadow-sm">
        {target === null ? (
          <>
            <h1 className="text-lg font-semibold">This link cannot be opened</h1>
            <p className="text-sm text-muted-foreground">
              Wardroom opens only addresses that start with http:// or https://.
            </p>
            {address !== '' && <TargetAddress address={address} />}
            <div className="flex justify-end">
              <Button variant="outline" onClick={stay}>
                Stay
              </Button>
            </div>
          </>
        ) : (
          <>
            <h1 className="text-lg font-semibold">You are leaving Wardroom</h1>
            <p className="text-sm text-muted-foreground">This link leads to</p>
            <TargetDomain target={target} />
            {/* The address as the browser reads it: what is shown is what "Continue" opens. */}
            <TargetAddress address={target.href} />
            <div className="flex justify-end gap-2">
              <Button variant="outline" onClick={stay}>
                Stay
              </Button>
              <Continue target={target} onClose={stay} sameTab />
            </div>
          </>
        )}
      </div>
    </main>
  )
}
