import { useState } from 'react'
import { toast } from 'sonner'
import { api } from '@/api/client'
import { problemMessage, UNEXPECTED_ERROR } from '@/api/problem'
import { Button } from '@/components/ui/button'
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog'
import { useAbout } from '@/settings/aboutState'

interface LeavingDialogProps {
  /** Where the link leads that was clicked, or `null` while no link asks. */
  target: URL | null
  onClose: () => void
}

/**
 * The question a link in an article asks before its target is opened (spec 007, "Leaving
 * Wardroom"). It shows where the link goes; "Continue" opens the target in a new tab, so the
 * article keeps its reading position. The target gets no referrer and no handle on this tab.
 *
 * In the Windows app (spec 026) the window is a browser of its own, without the owner's logins
 * and extensions. There "Continue" asks Wardroom to open the target in the default browser.
 */
export function LeavingDialog({ target, onClose }: LeavingDialogProps) {
  return (
    <Dialog
      open={target !== null}
      onOpenChange={(open) => {
        if (!open) {
          onClose()
        }
      }}
    >
      {target !== null && (
        <DialogContent className="max-w-lg">
          <DialogHeader>
            <DialogTitle>You are leaving Wardroom</DialogTitle>
            <DialogDescription>This link leads to</DialogDescription>
          </DialogHeader>
          <TargetDomain target={target} />
          {/* The address as the browser reads it: what is shown is what "Continue" opens. */}
          <TargetAddress address={target.href} />
          <DialogFooter>
            <Button variant="outline" onClick={onClose}>
              Stay
            </Button>
            <Continue target={target} onClose={onClose} />
          </DialogFooter>
        </DialogContent>
      )}
    </Dialog>
  )
}

interface ContinueProps {
  target: URL
  /** Called when the target was opened elsewhere and this place is no longer needed. */
  onClose: () => void
  /** The leaving page loads the target in its own tab; the dialog opens a new one. */
  sameTab?: boolean
}

/**
 * "Continue": a link to the target, or in the Windows app a button that opens it in the default
 * browser. The dialog draws it only while it is open, so a text without a clicked link asks the
 * backend nothing.
 */
export function Continue({ target, onClose, sameTab = false }: ContinueProps) {
  const windowsApp = useAbout().data?.windowsApp === true
  const [opening, setOpening] = useState(false)

  async function openInDefaultBrowser() {
    setOpening(true)
    const { error, response } = await api.POST('/api/windows-app/open-link', {
      body: { url: target.href },
    })
    setOpening(false)
    if (response.ok) {
      onClose()
    } else if (response.status !== 401) {
      toast.error(problemMessage(error, UNEXPECTED_ERROR))
    }
  }

  if (windowsApp) {
    return (
      <Button disabled={opening} onClick={() => void openInDefaultBrowser()}>
        Continue
      </Button>
    )
  }
  return (
    <Button asChild>
      {/* The target gets no referrer and no handle on a tab of Wardroom. */}
      <a
        href={target.href}
        target={sameTab ? undefined : '_blank'}
        rel="noopener noreferrer"
        onClick={sameTab ? undefined : onClose}
      >
        Continue
      </a>
    </Button>
  )
}

/** The domain, set apart from the rest of the address: a long address can hide where it leads. */
export function TargetDomain({ target }: { target: URL }) {
  return (
    <p className="text-xl font-semibold break-all" data-testid="target-domain">
      {target.hostname}
    </p>
  )
}

/** The complete address as plain text. It can be long, so it breaks anywhere. */
export function TargetAddress({ address }: { address: string }) {
  return (
    <p
      className="rounded-md bg-muted p-3 font-mono text-xs break-all text-muted-foreground"
      data-testid="target-address"
    >
      {address}
    </p>
  )
}
