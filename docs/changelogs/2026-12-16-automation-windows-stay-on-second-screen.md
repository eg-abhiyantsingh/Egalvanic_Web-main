# Automation windows stay on the second screen

- **Date:** 16 Dec 2026, 12:59–13:06 IST
- **Prompt:** "move the automation to the secondary screen"

## What went wrong

On 8 Dec we made automation browsers open on the second monitor. Two helpers do this:
- `BrowserScreen` for Selenium
- `.playwright-mcp/runner/screen.js` for the Playwright runner

Both ask macOS where the second screen is with a short `osascript` probe. If the probe failed or took longer than 5 s, the helper gave up and used the **main** screen.

That happened today. Three QA testers started browsers at the same time and the Mac was busy. One window (the ZP-5822 run) opened 1600 px wide over the main screen. The runner had passed `--window-size=1600,1080` with no window position.

The Selenium helper was worse: it cached the failed answer, so every later browser in that test run also opened on the main screen.

## Fix

`src/main/java/com/egalvanic/qa/utils/BrowserScreen.java` (Selenium) and `.playwright-mcp/runner/screen.js` (the Playwright runner, git-ignored) now share one approach:
1. The probe gets **2 tries of 15 s** instead of one try of 5 s.
2. Every good answer is saved to `/tmp/pw-second-screen.json` as left, top, width and height. Both helpers write it in the same format, so either one can use what the other found.
3. If both tries fail, the helper uses the **last known position** from that file instead of the main screen.
4. A failed probe is no longer cached as "main screen". Selenium caches the file's answer only when there is one, so with no file the next browser probes again.

Opting out still works: `-Dbrowser.screen=main`, `BROWSER_SCREEN=main` or `PW_SCREEN=main`.

## Proof (16 Dec)

| Case | Selenium `BrowserScreen` | Playwright `screen.js` |
|---|---|---|
| Probe works | `--window-position=-1280,0`, and the cache file is written | `-1280,0` + `1280x720` |
| Probe fails (`osascript` not on PATH / stubbed to throw), cache present | Uses the cached `-1280,0` | Uses the cached `-1280,0` + `1280x720` |
| Probe fails, no cache | Main screen (as before), not cached, so the next browser tries again | Main screen |

I also moved the open ZP-5822 test window fully onto the second screen, and told the testers to start browsers only through `pwslot.sh`. The mobile tester will keep the emulator, Simulator and Mac app windows there too.
