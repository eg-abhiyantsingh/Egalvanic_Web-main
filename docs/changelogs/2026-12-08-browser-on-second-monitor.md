# Test browsers open on the second monitor

**Date:** 8 Dec 2026, ~17:40 IST
**Prompt:** "when our automation browser run it open like popup is thier any way that it dont open in popup" → "can you open it on my second monitor always automatically"

## What changed

### New: `src/main/java/com/egalvanic/qa/utils/BrowserScreen.java`
`BrowserScreen.apply(ChromeOptions)` adds `--window-position=<left>,<top>` for the Mac's second monitor, then returns the same options object.

- **How it finds the monitor:** it asks macOS once per JVM, through a one-line `osascript -l JavaScript` (AppKit `NSScreen.screens`). The answer is cached, so 20 browsers in one run ask once.
- **Coordinates:** Chrome measures from the top-left of the main screen with y going down. AppKit measures from the bottom-left with y going up. So `top = mainHeight - (visibleY + visibleHeight)`. On this Mac the second screen (1280×720, left of the main screen) comes out as `-1280,0`.
- **When it does nothing:**
  - not macOS (CI runs on Linux)
  - a headless run (`-Dheadless=true` or a `--headless` argument)
  - only one screen connected
  - detection fails or takes more than 5 s
  - `-Dbrowser.screen=main` or env `BROWSER_SCREEN=main`
- **Why `--window-position` and not moving the window after start:** Chrome opens straight on the right screen, so nothing flashes on the main screen. `--start-maximized` and `maximize()` then fill the second screen.

### Every place that starts Chrome now goes through it (21 test files, 22 lines)
`new ChromeDriver(opts)` became `new ChromeDriver(com.egalvanic.qa.utils.BrowserScreen.apply(opts))`. This covers:
- `BaseTest` (the 103 classes built on it, plus `QaDriverDaemon`)
- every class that builds its own driver: AuthSmoke, RoleLoginE2E, SiteSelection, Monkey, ProductionSmoke and the rest

`BaseTest.tileWindow(...)` still moves a window wherever a test asks.

### Local Playwright runner (not in git: `.playwright-mcp/runner/`)
`screen.js` does the same detection for the scripted Playwright runs, and `pwrun.js` launches Chrome with its window arguments. The backup is `pwrun.js.bak-20261208`.

## Proof it works (8 Dec 2026)
| Check | Result |
|---|---|
| Detection | `-1280,0` (second screen, 1280×720) |
| Selenium probe, BaseTest options | opened at (-1280, 30); after `maximize()` 1280×690 on the second screen |
| Headless control | no `--window-position` added |
| Real BaseTest class `ApiDuplicateCallTestNG` (sign-in, site selection, test) | opened on the second screen, **1/1 passed** |
| Playwright runner, first window and a second sign-in context | both at x = -1280; page viewport still 1600×1000, so screenshots and videos are unchanged |

## Things to know
- The second screen is a bit smaller than the main one: maximized Selenium windows get a 1280-px-wide page instead of 1366. That's still MUI's large layout. If a test needs the main screen, run it with `-Dbrowser.screen=main`.
- If the second monitor is unplugged, browsers open on the main screen as before.
