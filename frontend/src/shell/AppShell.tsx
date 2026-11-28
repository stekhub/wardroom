import { Outlet, ScrollRestoration } from 'react-router'
import { SidebarInset, SidebarProvider, SidebarTrigger } from '@/components/ui/sidebar'
import { ShortcutsDialog } from '@/keyboard/ShortcutsDialog'
import { cn } from '@/lib/utils'
import { SearchField } from '@/search/SearchField'
import { useSearchPlace } from '@/search/searchState'
import { AppSidebar } from '@/shell/AppSidebar'
import { CredentialsNotice } from '@/shell/CredentialsNotice'
import { MAIN_CONTENT_ID, useCloseMenuOnPageChange, useFocusOnPageChange } from '@/shell/pageFocus'
import { SkipLink } from '@/shell/SkipLink'
import { SynchronizationAnnouncer } from '@/shell/SynchronizationAnnouncer'

/** The sidebar component remembers in this cookie whether the owner collapsed it. */
function sidebarWasCollapsed(): boolean {
  return document.cookie.split('; ').includes('sidebar_state=false')
}

/** The frame of the application once logged in: the sidebar and, next to it, the current view. */
export function AppShell() {
  return (
    <SidebarProvider defaultOpen={!sidebarWasCollapsed()}>
      <SkipLink />
      <AppSidebar />
      <MainArea />
    </SidebarProvider>
  )
}

/** The main area. It is a component of its own because closing the menu needs the sidebar state. */
function MainArea() {
  useFocusOnPageChange()
  useCloseMenuOnPageChange()
  const searchPlace = useSearchPlace()

  return (
    <SidebarInset id={MAIN_CONTENT_ID} tabIndex={-1} className="min-w-0 outline-none">
      {/* The top bar (spec 016): on the pages of a group and on the results page it has the search
          field, centered like the content. In a narrow window the sidebar is hidden and opens over
          the page with the button here; a page without the field has only that button. */}
      <div
        className={cn(
          'flex items-center gap-2 px-2 pt-2 md:px-6 md:pt-4',
          searchPlace === null && 'md:hidden',
        )}
      >
        <SidebarTrigger aria-label="Open the menu" className="md:hidden" />
        {searchPlace !== null && (
          <div className="mx-auto w-full max-w-3xl min-w-0">
            <SearchField place={searchPlace} />
          </div>
        )}
      </div>
      <CredentialsNotice />
      <Outlet />
      {/* A new view opens at the top; going back returns to where the view was left. */}
      <ScrollRestoration />
      {/* The list of keys, opened with `?` on every page (spec 014). */}
      <ShortcutsDialog />
      {/* The synchronization status as a status message for screen readers (spec 015). */}
      <SynchronizationAnnouncer />
    </SidebarInset>
  )
}
