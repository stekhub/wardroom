# 017. Installable web app

- Status: Accepted
- Date: 2026-11-23, accepted on 2026-12-10
- Related: [UI concept](../../product/ui-concept.md), [spec 013](../013-dark-theme/spec.md), [spec 015](../015-accessibility-and-mobile-fixes/spec.md)

## Scope

Wardroom can be added to the home screen of a phone or installed on a computer, and then opens like an app, with its own name and icon. Step 27 of the [implementation plan](../../implementation-plan.md), after 1.0.

## Decisions

Decided by the owner on 2026-11-23:

1. A web app manifest, icons and the tags in the page header.
2. No service worker and no offline use.

On 2026-12-10 the owner asked for the step to be implemented, with the spec as it was. The details below were built as written and stay open to a veto at the review.

## Details added by the AI assistant

Open to a veto by the owner:

1. The app opens without the address bar of the browser (`display: standalone`), at the start page of Wardroom.
2. The bar of the phone takes the color of the theme: one color for light and one for dark.
3. On phones with a notch or rounded corners, the content keeps clear of them.
4. The user guide explains that some browsers install an app only over HTTPS, and that on an iPhone the app keeps its own login, apart from the browser.

## User stories

- As the owner, I open Wardroom from the home screen of my phone like any other app.
- As the owner, Wardroom on my phone has no address bar and its own icon.

## Functional requirements

- The manifest gives the name "Wardroom", the start address `/`, `display: standalone`, and the icons.
- Icons of 192 and 512 pixels, and one of 512 pixels with the logo inside the safe zone for icons that the system cuts into a circle or other shape (`maskable`). An icon of 180 pixels for iPhones.
- The page header has the link to the manifest, the iPhone icon, the name for iPhones and the theme color for light and dark.
- Links that lead out of Wardroom open in the browser, as today.
- The manifest and the icons are reachable without a session, because the system reads them before the login.

## API contracts

None. The manifest is a static file (`/manifest.webmanifest`, media type `application/manifest+json`).

## Technical design

- The manifest and the icons are static files of the frontend, in `frontend/public`. The icons are made from `assets/logo/` once and committed.
- The security configuration lets the manifest and the icons through without a session.
- `viewport-fit=cover` and padding with `env(safe-area-inset-*)` keep the content clear of the notch.
- The Content Security Policy stays unchanged: the manifest comes from Wardroom itself.

## Data model changes

None.

## Error handling

None.

## Security considerations

- The manifest and the icons contain no data of the owner.

## Testing requirements

- The manifest is served without a session, with its media type, and lists the icons, which exist.
- The page header contains the manifest link, the iPhone icon and the theme colors.
- By hand: added to the home screen of an Android phone and an iPhone, it opens without the address bar and with the icon.

## Changes during implementation

2026-12-10, by the AI assistant, open to a veto:

- **The color of the bar follows the theme that is drawn,** not only the setting of the operating system. The page header has one color for a light and one for a dark system, as decided. `theme.js` and the theme code set both to the color of the theme the owner chose in "Preferences" (spec 013), or the bar of a dark Wardroom on a light phone would be white. The colors are the backgrounds of the two themes, `#ffffff` and `#121212`.
- **The manifest is answered by a small controller,** not as a plain file. The web server does not know the media type of a manifest and sent it as unnamed data; the test of the media type found it. The file itself stays in `frontend/public`. "API contracts" still holds: the address and the media type are the ones named there.
- **The security configuration needed no change.** It asks for a session only below `/api`; every file of the frontend is served without one already. A test checks it for the manifest and the icons.
- **The icons are in `/icons/`.** The ones of 192 and 512 pixels are the logo on a white tile with rounded corners, as the icon of the Windows app ([spec 026](../026-windows-app/spec.md)). The maskable one and the one for iPhones have a white background to the edges.
- **The manifest also has** `id` and `scope` (both `/`), a short name, and white as the background while the app starts.
- **Safe areas:** the body keeps them free. The pages that fill the window are as high as the window without them, and the sidebar and the menu of a narrow window, which are fixed to the window, keep them free themselves.
- **The check by hand:** the AI assistant has no phone and checked the manifest, the icons and the header in a browser on a computer. The owner installed Wardroom on an Android phone on 2026-12-11. An iPhone was not checked.

## Implementation tasks

1. Icons from the logo.
2. Manifest and the tags in the page header.
3. Security configuration for the files.
4. Safe areas in the layout.
5. User guide: adding Wardroom to the home screen.
