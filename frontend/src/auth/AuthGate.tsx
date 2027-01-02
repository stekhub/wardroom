import { Outlet } from 'react-router'
import { useAuthState } from '@/auth/authState'
import { BackendUnreachable } from '@/auth/BackendUnreachable'
import { EntryPageSkeleton } from '@/auth/EntryPageSkeleton'
import { LoginPage } from '@/auth/LoginPage'
import { SetupWizard } from '@/auth/SetupWizard'
import { useDraftOpen } from '@/posting/draftGuard'

/**
 * Decides what is shown at every URL (spec 001): the first-run wizard while no account exists,
 * the login page without a session, and the application otherwise. After a login the owner is at
 * the URL that was opened.
 *
 * When the session ends while a draft is written, the application stays behind the login page,
 * hidden and out of reach, so the draft is there again after the login (spec 009, "Drafts").
 */
export function AuthGate() {
  const authState = useAuthState()
  const draftOpen = useDraftOpen()

  if (authState.isPending) {
    return <EntryPageSkeleton />
  }
  if (authState.isError && !(draftOpen && authState.data !== undefined)) {
    return (
      <BackendUnreachable
        onRetry={() => void authState.refetch()}
        isRetrying={authState.isFetching}
      />
    )
  }
  if (authState.data.status === 'setup') {
    return <SetupWizard />
  }
  const loggedIn = authState.data.status === 'authenticated'
  return (
    <>
      {!loggedIn && <LoginPage />}
      {(loggedIn || draftOpen) && (
        <div hidden={!loggedIn} inert={!loggedIn} className={loggedIn ? 'contents' : undefined}>
          <Outlet />
        </div>
      )}
    </>
  )
}
