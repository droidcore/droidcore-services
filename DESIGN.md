# DroidCore design system

DroidCore lives inside Android Settings, so it should feel like part of the phone. Since 0.2.1 it uses Material 3 Expressive on every Android version, drawn with platform views and the phone's own font and wallpaper colors.

Measurements come from AOSP `SettingsLib` (`SettingsTheme` and `CollapsingToolbarBaseActivity`, lineage-24.0). No AOSP code or artwork is copied.

## Principles

1. **One expressive style.** Grouped rounded surfaces, tinted icon circles and large pill buttons, as in Settings on Android 16.
2. **Show real state.** A summary reports what the phone or server last confirmed. If something is unknown, say so.
3. **One decision at a time.** Sensitive actions get their own screen or a confirmation that names the consequence.
4. **Plain words.** Say "Sign out this device", not "Revoke session". No server addresses or protocol names in ordinary flows, except the repository details a person has to copy.

## Color

Components use roles, never literal colors.

| Role | Android 7–11 light / dark | Android 12–13 | Android 14+ |
| --- | --- | --- | --- |
| `dc_bg` page | `#EFF2EC` / `#101411` | `system_neutral2_50` / `neutral1_900` | `system_surface_container_low_*` |
| `dc_surface` grouped rows | `#FBFDF8` / `#1C211D` | `system_neutral1_0` / `neutral2_800` | `system_surface_bright_*` |
| `dc_field` fields | `#DFE4DC` / `#2B302B` | `system_neutral2_100` / `700` | `system_surface_container_highest_*` |
| `dc_container` icon circles | `#B0F1C3` / `#0B522C` | `system_accent1_100` / `700` | `system_primary_container_*` |
| `dc_text` | `#191D1A` / `#E1E3DE` | `system_neutral1_900` / `100` | `system_on_surface_*` |
| `dc_secondary` | `#414942` / `#C1C9C0` | `system_neutral2_700` / `200` | `system_on_surface_variant_*` |
| `dc_primary` | `#176C3E` / `#86DFA4` | `system_accent1_600` / `200` | `system_primary_*` |
| `dc_error` | `#BA1A1A` / `#FFB4AB` | same | same |

The static palette is the DroidCore green. Android 12 and later follow the wallpaper instead. The green robot-and-gear logo keeps its own colors everywhere and is the only fixed brand element.

Color never carries meaning alone: errors also have an icon and text.

## Type

Platform font only.

| Use | Size |
| --- | --- |
| Page title, expanded | 36sp medium |
| Page title, collapsed | 20sp |
| Row title | 18sp |
| Row summary, body | 14sp |
| Category label | 14sp, primary color |
| Button | 14sp medium, primary 16sp |

All text uses `sp`, wraps, and has no fixed height.

## Spacing and shape

| Token | Value |
| --- | --- |
| Row inset | 16dp inside groups, 24dp for text (16dp before Android 12) |
| Row icon | 24dp in a 40dp tinted circle |
| Row minimum height | 72dp with a summary, 56dp without |
| Touch target | at least 48dp |
| Content width | at most 720dp, centered on large screens |
| Group corners | 20dp outside, 4dp between rows, 2dp gap |
| Field corners | 16dp |
| Button shape | full pill |

No shadows, gradients, or cards inside cards. A row is one segment of its group, not a card of its own.

## Android components

| Component | Rules |
| --- | --- |
| Page | Back button, large title that collapses on scroll, one scrolling column, content under the system bars with correct insets |
| Category | Groups related rows. Never used for a single obvious row |
| Row | Icon, title, optional summary. The whole row is the target. No chevrons, as in Settings |
| Switch row | Only for something that turns on or off immediately. Announced as one control |
| Info row | Not clickable and not focusable as a button |
| Button | One filled button per screen. Others are text buttons. Destructive buttons use the error color |
| Field | Visible label, autofill hint, error text below the field and announced |
| Banner | Icon plus text for errors, offline and success. A polite live region |
| Progress | Thin indeterminate bar under the toolbar. Existing content stays visible |
| Dialog | The platform `AlertDialog`. Title asks the question, buttons name the action |

### States

Every screen that loads data handles all of these: loading, content, empty, offline, signed out, expired session, not available on this server, and error with a retry.

Screens rebuild only when their state changes. Returning to a screen keeps its scroll position and accessibility focus and never repeats a server action.

## Navigation

```text
DroidCore Settings
├── DroidCore Account
│   ├── Profile
│   ├── Account information
│   ├── Password & security
│   ├── Signed-in devices
│   └── Sign out
├── Store
├── Corefind
├── Privacy & permissions
└── DroidCore Services
```

- The entry is a Settings tile. DroidCore has no launcher icon.
- Signed out, the first item is sign-in. Store still shows the public repository.
- Setup has five steps, can be skipped at any step, and stays available from DroidCore Settings. On a new LineageOS phone it is also a step in the Setup Wizard, with four pages, because the screen lock and Corefind come later.
- The lost mode page is the one full-screen design: a scalloped shape, one headline, the owner's message and two large buttons. Back always leads to the normal lock screen.

## Website

The account website is the companion to these screens and uses the same names, order and green static palette.

- Seven real tabs, each with its own address: Overview, Personal information, Security, Devices, Store, Privacy, About.
- Side navigation from 900px, scrolling top tabs below that.
- Sections are separated by space and hairlines, not boxes.
- System font, 16px body, 44px minimum targets.
- Destructive actions use a native `<dialog>` that asks for the password.
- Motion is limited to color changes under 150ms and is off with `prefers-reduced-motion`.

## Accessibility

- Contrast at least 4.5:1 for text and 3:1 for controls and focus rings.
- Works at 200% font size, in landscape and with a keyboard.
- Every icon-only control has a label. Decorative icons are hidden from TalkBack.
- Status changes are announced without moving focus.
- Animations follow the system animator setting.
