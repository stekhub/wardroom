import { afterEach, beforeEach, expect, test } from 'vitest'
import page from '../../index.html?raw'
import manifestText from '../../public/manifest.webmanifest?raw'
import themeScript from '../../public/theme.js?raw'
import { chooseTheme, startTheme, THEME_COLORS, THEME_STORAGE_KEY } from '@/theme/themeState'

/** The icon files of `public/icons`, by their path in the sources. */
const iconFiles = import.meta.glob('../../public/icons/*.png', { query: '?url', eager: true })

interface ManifestIcon {
  src: string
  sizes: string
  type: string
  purpose: string
}

interface Manifest {
  name: string
  start_url: string
  display: string
  icons: ManifestIcon[]
}

const manifest = JSON.parse(manifestText) as Manifest

/** The header of `index.html`, as the browser has it when the page loads. */
function pageHeader(): Document {
  return new DOMParser().parseFromString(page, 'text/html')
}

function existsInPublic(address: string): boolean {
  return `../../public${address}` in iconFiles
}

/** The colors of the bar of a phone, as the page names them now. */
function barColors(): (string | null)[] {
  return [...document.querySelectorAll('meta[name="theme-color"]')].map((bar) =>
    bar.getAttribute('content'),
  )
}

let stopTheme: () => void = () => undefined

beforeEach(() => {
  for (const bar of pageHeader().querySelectorAll('meta[name="theme-color"]')) {
    document.head.append(document.importNode(bar, true))
  }
})

afterEach(() => {
  stopTheme()
  stopTheme = () => undefined
  for (const bar of document.querySelectorAll('meta[name="theme-color"]')) {
    bar.remove()
  }
  document.documentElement.classList.remove('dark')
  window.localStorage.clear()
})

test('the manifest names the app, its start page and how it opens', () => {
  expect(manifest.name).toBe('Wardroom')
  expect(manifest.start_url).toBe('/')
  expect(manifest.display).toBe('standalone')
})

test('the manifest lists icons of 192 and 512 pixels and a maskable one, and they exist', () => {
  expect(manifest.icons.map((icon) => `${icon.sizes} ${icon.purpose}`)).toEqual([
    '192x192 any',
    '512x512 any',
    '512x512 maskable',
  ])
  for (const icon of manifest.icons) {
    expect(icon.type).toBe('image/png')
    expect(existsInPublic(icon.src), icon.src).toBe(true)
  }
})

test('the page header has the manifest, the icon and the name for iPhones', () => {
  const header = pageHeader()

  expect(header.querySelector('link[rel="manifest"]')?.getAttribute('href')).toBe(
    '/manifest.webmanifest',
  )
  const iPhoneIcon = header.querySelector('link[rel="apple-touch-icon"]')?.getAttribute('href')
  expect(iPhoneIcon).toBe('/icons/apple-touch-icon.png')
  expect(existsInPublic(iPhoneIcon ?? '')).toBe(true)
  expect(
    header.querySelector('meta[name="apple-mobile-web-app-title"]')?.getAttribute('content'),
  ).toBe('Wardroom')
})

test('the page header has the theme color for light and for dark', () => {
  const header = pageHeader()

  expect(
    header
      .querySelector('meta[name="theme-color"][media="(prefers-color-scheme: light)"]')
      ?.getAttribute('content'),
  ).toBe(THEME_COLORS.light)
  expect(
    header
      .querySelector('meta[name="theme-color"][media="(prefers-color-scheme: dark)"]')
      ?.getAttribute('content'),
  ).toBe(THEME_COLORS.dark)
})

test('the page reaches the edges of the screen, so the safe areas apply', () => {
  expect(pageHeader().querySelector('meta[name="viewport"]')?.getAttribute('content')).toContain(
    'viewport-fit=cover',
  )
})

test('the bar takes the color of the chosen theme, whatever the operating system has', () => {
  stopTheme = startTheme()

  chooseTheme('dark')
  expect(barColors()).toEqual([THEME_COLORS.dark, THEME_COLORS.dark])

  chooseTheme('light')
  expect(barColors()).toEqual([THEME_COLORS.light, THEME_COLORS.light])
})

test('the theme script sets the color of the bar before the application starts', () => {
  // The test runs the file exactly as the browser loads it, before any module of the application.
  // eslint-disable-next-line @typescript-eslint/no-implied-eval
  const runThemeScript = new Function(themeScript) as () => void

  window.localStorage.setItem(THEME_STORAGE_KEY, 'dark')
  runThemeScript()
  expect(barColors()).toEqual([THEME_COLORS.dark, THEME_COLORS.dark])

  document.documentElement.classList.remove('dark')
  window.localStorage.setItem(THEME_STORAGE_KEY, 'light')
  runThemeScript()
  expect(barColors()).toEqual([THEME_COLORS.light, THEME_COLORS.light])
})
