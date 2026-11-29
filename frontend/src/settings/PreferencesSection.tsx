import { PanelBottom, PanelRight } from 'lucide-react'
import type { ReactNode } from 'react'
import { Checkbox } from '@/components/ui/checkbox'
import { Label } from '@/components/ui/label'
import { RadioGroup, RadioGroupItem } from '@/components/ui/radio-group'
import {
  setKeyboardShortcutsEnabled,
  useKeyboardShortcutsEnabled,
} from '@/keyboard/shortcutSetting'
import { ShortcutList } from '@/keyboard/ShortcutList'
import { SettingsSectionFrame } from '@/settings/SettingsSectionFrame'
import { chooseTheme, type ThemeChoice, useTheme } from '@/theme/themeState'
import {
  type ArticlePlace,
  chooseArticlePlace,
  chooseView,
  useArticlePlace,
  useViewChoice,
  type ViewChoice,
} from '@/view/viewSetting'

const THEME_CHOICES: readonly { value: ThemeChoice; label: string }[] = [
  { value: 'light', label: 'Light' },
  { value: 'dark', label: 'Dark' },
  { value: 'system', label: 'System' },
]

const VIEW_CHOICES: readonly { value: ViewChoice; label: string; description: string }[] = [
  {
    value: 'cards',
    label: 'Cards',
    description: 'The discussions as a list of cards. A discussion opens on a page of its own.',
  },
  {
    value: 'classic',
    label: 'Classic',
    description:
      'A compact list of subjects and a reading pane for the article you select. Only on wide screens: a narrow screen always shows the cards.',
  },
]

const ARTICLE_PLACES: readonly {
  value: ArticlePlace
  label: string
  description: string
  icon: ReactNode
}[] = [
  {
    value: 'beside',
    label: 'On the right',
    description: 'Three columns: your groups, the list, and the article to the right of it.',
    icon: <PanelRight aria-hidden="true" className="size-4 text-muted-foreground" />,
  },
  {
    value: 'below',
    label: 'At the bottom',
    description: 'The list as a table with columns at full width, and the article under it.',
    icon: <PanelBottom aria-hidden="true" className="size-4 text-muted-foreground" />,
  },
]

/**
 * The settings section "Preferences": the theme (spec 013), the view of the groups (spec 019) and
 * the keyboard shortcuts (spec 014).
 * Its settings are kept in this browser and take effect at once, so it has no save button.
 */
export function PreferencesSection() {
  const { choice } = useTheme()
  const shortcutsEnabled = useKeyboardShortcutsEnabled()
  const view = useViewChoice()
  const articlePlace = useArticlePlace()

  return (
    <SettingsSectionFrame title="Preferences">
      <p className="text-sm text-muted-foreground">
        These settings are stored in this browser. Other browsers and devices keep their own.
      </p>
      <div className="grid gap-3">
        <Label id="theme-label">Theme</Label>
        <RadioGroup
          aria-labelledby="theme-label"
          value={choice}
          onValueChange={(value) => {
            chooseTheme(value as ThemeChoice)
          }}
          className="flex flex-wrap gap-6"
        >
          {THEME_CHOICES.map((themeChoice) => (
            <div key={themeChoice.value} className="flex items-center gap-2">
              <RadioGroupItem value={themeChoice.value} id={`theme-${themeChoice.value}`} />
              <Label htmlFor={`theme-${themeChoice.value}`} className="font-normal">
                {themeChoice.label}
              </Label>
            </div>
          ))}
        </RadioGroup>
        <p className="text-sm text-muted-foreground">
          System follows the light or dark setting of your device.
        </p>
      </div>
      <div className="grid gap-3">
        <Label id="view-label">View of a group</Label>
        <RadioGroup
          aria-labelledby="view-label"
          value={view}
          onValueChange={(value) => {
            chooseView(value as ViewChoice)
          }}
          className="grid gap-3"
        >
          {VIEW_CHOICES.map((viewChoice) => (
            <ChoiceWithDescription
              key={viewChoice.value}
              id={`view-${viewChoice.value}`}
              value={viewChoice.value}
              label={viewChoice.label}
              description={viewChoice.description}
            />
          ))}
        </RadioGroup>
        {/* The options of the classic view stand under it, set in from the left. */}
        {view === 'classic' && (
          <div className="ml-2 grid gap-3 border-l-2 pl-6">
            <Label id="reading-pane-label">Reading pane of the classic view</Label>
            <RadioGroup
              aria-labelledby="reading-pane-label"
              value={articlePlace}
              onValueChange={(value) => {
                chooseArticlePlace(value as ArticlePlace)
              }}
              className="grid gap-3"
            >
              {ARTICLE_PLACES.map((place) => (
                <ChoiceWithDescription
                  key={place.value}
                  id={`reading-pane-${place.value}`}
                  value={place.value}
                  label={place.label}
                  description={place.description}
                  icon={place.icon}
                />
              ))}
            </RadioGroup>
          </div>
        )}
      </div>
      <div className="grid gap-3">
        <div className="flex items-center gap-2">
          <Checkbox
            id="keyboard-shortcuts"
            checked={shortcutsEnabled}
            onCheckedChange={(checked) => {
              setKeyboardShortcutsEnabled(checked === true)
            }}
          />
          <Label htmlFor="keyboard-shortcuts">Keyboard shortcuts</Label>
        </div>
        <p className="text-sm text-muted-foreground">
          Single keys for reading in a group and in a discussion. They do nothing while you type in
          a field. Press ? to see them anywhere.
        </p>
        <ShortcutList />
      </div>
    </SettingsSectionFrame>
  )
}

/** A choice of a radio group with a line below its name that says what it does. */
function ChoiceWithDescription({
  id,
  value,
  label,
  description,
  icon,
}: {
  id: string
  value: string
  label: string
  description: string
  /** A small picture of the choice, in front of its name. */
  icon?: ReactNode
}) {
  return (
    <div className="flex items-start gap-2">
      <RadioGroupItem value={value} id={id} aria-describedby={`${id}-description`} />
      <div className="grid gap-1">
        <Label htmlFor={id} className="font-normal">
          {icon}
          {label}
        </Label>
        <p id={`${id}-description`} className="text-sm text-muted-foreground">
          {description}
        </p>
      </div>
    </div>
  )
}
