import { ExternalLink } from 'lucide-react'
import { type ReactNode, type SyntheticEvent, useId, useState } from 'react'
import { toast } from 'sonner'
import { problemMessage, UNEXPECTED_ERROR } from '@/api/problem'
import { Button } from '@/components/ui/button'
import { Checkbox } from '@/components/ui/checkbox'
import { Label } from '@/components/ui/label'
import { Skeleton } from '@/components/ui/skeleton'
import { useAbout } from '@/settings/aboutState'
import { type Settings, useSaveSettings, useSettings } from '@/settings/settingsState'
import { SettingsSectionFrame } from '@/settings/SettingsSectionFrame'
import { HeaderLogo } from '@/theme/WardroomLogo'
import {
  type Update,
  useAskForUpdateAgain,
  useAvailableVersion,
  useDismissUpdate,
} from '@/updates/updateState'

/**
 * The repository of Wardroom. A modified version keeps this link as its "Based on Wardroom" and
 * adds its own (ADR 0011).
 */
export const REPOSITORY = 'https://github.com/stekhub/wardroom'

/** How the Windows app is updated (spec 026). */
export const WINGET_UPGRADE = 'winget upgrade stekhub.Wardroom'

/** The part of the user guide that explains how to update. */
const UPDATE_GUIDE = '/blob/main/docs/user-guide.md#backups-and-updates'

const externalLink =
  'inline-flex min-h-6 items-center gap-1 text-primary underline underline-offset-2 hover:no-underline'

/**
 * The settings section "About": version, the hint that a newer version is available and the
 * setting of its check (spec 025), license and the links to the repository (UI concept).
 */
export function AboutSection() {
  const about = useAbout()
  const settings = useSettings()
  const update = useAvailableVersion()

  return (
    <SettingsSectionFrame title="About">
      <div className="grid gap-2">
        <HeaderLogo alt="Wardroom" className="h-12 w-fit" />
        {about.data !== undefined && (
          <p className="text-sm">
            {about.data.version == null ? 'Development build' : `Version ${about.data.version}`}
            {about.data.windowsApp && ' · Windows app'}
          </p>
        )}
        {about.data === undefined && about.isError && (
          <p className="text-sm text-destructive">The version could not be loaded.</p>
        )}
        {about.data === undefined && !about.isError && (
          <Skeleton aria-hidden="true" className="h-5 w-32" />
        )}
        {update !== null && (
          <UpdateHint update={update} windowsApp={about.data?.windowsApp === true} />
        )}
      </div>
      {settings.data !== undefined && <UpdateCheckForm settings={settings.data} />}
      {settings.data === undefined && settings.isError && (
        <p className="text-sm text-destructive">The settings could not be loaded.</p>
      )}
      {settings.data === undefined && !settings.isError && (
        <Skeleton aria-hidden="true" className="h-16 w-full" />
      )}
      <p className="text-sm text-muted-foreground">
        Wardroom is free software under the GNU Affero General Public License, version 3 or later:{' '}
        <RepositoryLink path="/blob/main/LICENSE">license</RepositoryLink> and{' '}
        <RepositoryLink path="/blob/main/LICENSE-ADDITIONAL-TERMS.md">
          additional terms
        </RepositoryLink>
        .
      </p>
      <ul className="grid gap-2 text-sm">
        <li>
          <RepositoryLink path="">Source code</RepositoryLink>
        </li>
        <li>
          <RepositoryLink path="/blob/main/docs/user-guide.md">User guide</RepositoryLink>
        </li>
        <li>
          <RepositoryLink path={UPDATE_GUIDE}>How to update</RepositoryLink>
        </li>
        <li>
          <RepositoryLink path="/issues">Report a problem</RepositoryLink>
        </li>
      </ul>
    </SettingsSectionFrame>
  )
}

/**
 * "Wardroom 1.1.0 is available." with the release notes and "Dismiss" (spec 025). The Windows app
 * adds the command that updates it (spec 026).
 */
function UpdateHint({ update, windowsApp }: { update: Update; windowsApp: boolean }) {
  const dismissUpdate = useDismissUpdate()
  const [dismissing, setDismissing] = useState(false)
  const version = update.availableVersion ?? ''

  async function dismiss() {
    setDismissing(true)
    const dismissed = await dismissUpdate(version)
    setDismissing(false)
    if (!dismissed) {
      toast.error(UNEXPECTED_ERROR)
    }
  }

  return (
    <div className="grid gap-1 text-sm">
      <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
        <p className="font-medium">Wardroom {version} is available.</p>
        {update.releaseNotesUrl != null && (
          <a
            href={update.releaseNotesUrl}
            target="_blank"
            rel="noopener noreferrer"
            className={externalLink}
          >
            Release notes <ExternalLink aria-hidden="true" className="size-3.5" />
            <span className="sr-only">(opens in a new tab)</span>
          </a>
        )}
        <Button
          type="button"
          variant="outline"
          size="sm"
          disabled={dismissing}
          onClick={() => void dismiss()}
        >
          Dismiss
        </Button>
      </div>
      {windowsApp && (
        <p className="text-muted-foreground">
          Update with: <code className="font-mono text-foreground">{WINGET_UPGRADE}</code>
        </p>
      )}
    </div>
  )
}

/** "Check for new versions", with the save button every settings section has (spec 025). */
function UpdateCheckForm({ settings }: { settings: Settings }) {
  const saveSettings = useSaveSettings()
  const askForUpdateAgain = useAskForUpdateAgain()
  const checkboxId = useId()
  const hintId = useId()
  const [checkEnabled, setCheckEnabled] = useState(settings.updateCheckEnabled)
  const [saving, setSaving] = useState(false)

  async function save(event: SyntheticEvent) {
    event.preventDefault()
    setSaving(true)
    const { data, error, response } = await saveSettings(settings, {
      updateCheckEnabled: checkEnabled,
    })
    setSaving(false)
    if (data !== undefined) {
      toast.success('Settings saved')
      // With the check switched off there is no hint any more.
      void askForUpdateAgain()
    } else if (response.status !== 401) {
      toast.error(problemMessage(error, UNEXPECTED_ERROR))
    }
  }

  return (
    <form className="grid gap-3" onSubmit={(event) => void save(event)}>
      <div className="grid gap-1">
        <div className="flex items-center gap-2">
          <Checkbox
            id={checkboxId}
            aria-describedby={hintId}
            checked={checkEnabled}
            onCheckedChange={(checked) => {
              setCheckEnabled(checked === true)
            }}
          />
          <Label htmlFor={checkboxId}>Check for new versions</Label>
        </div>
        <p id={hintId} className="text-xs text-muted-foreground">
          Once a day, Wardroom asks GitHub for the latest release. It sends the version of Wardroom
          and nothing else.
        </p>
      </div>
      <div>
        <Button type="submit" disabled={checkEnabled === settings.updateCheckEnabled || saving}>
          Save
        </Button>
      </div>
    </form>
  )
}

/** A link into the repository, opened in a new tab. */
function RepositoryLink({ path, children }: { path: string; children: ReactNode }) {
  return (
    <a href={REPOSITORY + path} target="_blank" rel="noopener noreferrer" className={externalLink}>
      {children} <ExternalLink aria-hidden="true" className="size-3.5" />
      <span className="sr-only">(opens in a new tab)</span>
    </a>
  )
}
