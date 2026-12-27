import { Newspaper, Search, Settings } from 'lucide-react'
import { Link, useLocation } from 'react-router'
import { Button } from '@/components/ui/button'
import {
  Sidebar,
  SidebarContent,
  SidebarGroup,
  SidebarHeader,
  SidebarMenu,
  SidebarMenuButton,
  SidebarMenuItem,
  SidebarRail,
  SidebarSeparator,
  SidebarTrigger,
  useSidebar,
} from '@/components/ui/sidebar'
import { Tooltip, TooltipContent, TooltipTrigger } from '@/components/ui/tooltip'
import { SubscriptionList } from '@/shell/SubscriptionList'
import { LogoMark } from '@/theme/WardroomLogo'
import { UpdateDot } from '@/updates/UpdateDot'
import { useAvailableVersion } from '@/updates/updateState'

/**
 * The sidebar of the UI concept: logo, name and settings button, the buttons "Discover groups"
 * and "Newest", and the subscribed groups. Collapsed, it keeps a narrow column of icons.
 */
export function AppSidebar() {
  const location = useLocation()
  const { isMobile } = useSidebar()
  const update = useAvailableVersion()
  // The words of the update hint (spec 025); the dot on the button only points to them.
  const settingsLabel =
    update === null
      ? 'Settings'
      : `Settings · Wardroom ${update.availableVersion ?? ''} is available`

  return (
    <Sidebar collapsible="icon">
      {/* The landmark of the sidebar, so a screen reader finds and skips it (spec 015). */}
      <nav aria-label="Sidebar" className="flex min-h-0 flex-1 flex-col">
        <SidebarHeader>
          <div className="flex items-center gap-1 group-data-[collapsible=icon]:flex-col">
            <Link
              to="/"
              className="flex min-w-0 flex-1 items-center gap-2 rounded-md p-1 outline-none focus-visible:ring-2 focus-visible:ring-sidebar-ring"
            >
              <LogoMark alt="" className="h-auto w-12 shrink-0 group-data-[collapsible=icon]:w-6" />
              <span className="truncate text-base font-semibold group-data-[collapsible=icon]:hidden">
                Wardroom
              </span>
            </Link>
            <Tooltip>
              <TooltipTrigger asChild>
                <Button variant="ghost" size="icon-sm" asChild>
                  <Link to="/settings" aria-label={settingsLabel} className="relative">
                    <Settings />
                    {update !== null && <UpdateDot className="absolute top-0.5 right-0.5" />}
                  </Link>
                </Button>
              </TooltipTrigger>
              <TooltipContent>{settingsLabel}</TooltipContent>
            </Tooltip>
            {isMobile ? (
              // The menu of a narrow screen puts the focus on its first button when it opens. A
              // tooltip would then show at once, so this button has a name and no tooltip.
              <SidebarTrigger aria-label="Close the menu" />
            ) : (
              <Tooltip>
                <TooltipTrigger asChild>
                  <SidebarTrigger />
                </TooltipTrigger>
                <TooltipContent>Collapse or expand the sidebar</TooltipContent>
              </Tooltip>
            )}
          </div>
          <SidebarMenu>
            <SidebarMenuItem>
              <SidebarMenuButton
                asChild
                tooltip="Discover groups"
                isActive={location.pathname.startsWith('/discover')}
              >
                <Link to="/discover">
                  <Search />
                  <span>Discover groups</span>
                </Link>
              </SidebarMenuButton>
            </SidebarMenuItem>
            <SidebarMenuItem>
              <SidebarMenuButton
                asChild
                tooltip="Newest"
                isActive={location.pathname.startsWith('/newest')}
              >
                <Link to="/newest">
                  <Newspaper />
                  <span>Newest</span>
                </Link>
              </SidebarMenuButton>
            </SidebarMenuItem>
          </SidebarMenu>
        </SidebarHeader>
        {/* The separator has side margins. Without this, its own rule for a full width wins and it
          reaches past the edge of the sidebar. */}
        <SidebarSeparator className="data-horizontal:w-auto" />
        <SidebarContent>
          <SidebarGroup>
            <SubscriptionList />
          </SidebarGroup>
        </SidebarContent>
      </nav>
      <SidebarRail />
    </Sidebar>
  )
}
