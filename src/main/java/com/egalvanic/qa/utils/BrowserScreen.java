package com.egalvanic.qa.utils;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.openqa.selenium.chrome.ChromeOptions;

/**
 * Opens local, headed test browsers on the Mac's SECOND monitor when one is connected, so test
 * windows stop popping up over the main screen (repo owner request, 8 Dec 2026).
 *
 * <p>No effect when: not macOS (CI runs on Linux), the run is headless, only one screen is
 * connected, detection fails, or {@code -Dbrowser.screen=main} / env {@code BROWSER_SCREEN=main}.
 * Windows the test later moves itself (e.g. {@code BaseTest.tileWindow}) still go where the test
 * puts them; {@code maximize()} maximizes on the second screen.
 *
 * <p>Coordinates: Chrome's {@code --window-position} uses a top-left origin on the primary screen
 * (y down); AppKit's NSScreen frames use a bottom-left origin (y up), so
 * {@code top = primaryHeight - (visibleY + visibleHeight)}.
 */
public final class BrowserScreen {

    private static final String DETECT_JXA =
            "ObjC.import('AppKit'); const s=$.NSScreen.screens;"
            + " if (s.count < 2) { '' } else {"
            + " const m=s.objectAtIndex(0).frame; const v=s.objectAtIndex(1).visibleFrame;"
            + " Math.round(v.origin.x) + ',' + Math.round(m.size.height - (v.origin.y + v.size.height)) }";

    /** "left,top" of the second screen, "" when there is none; null until first looked up. */
    private static volatile String cachedPosition;

    private BrowserScreen() {
    }

    /**
     * Adds {@code --window-position} for the second screen to {@code options} when it applies,
     * and returns the same object so it can wrap a constructor argument:
     * {@code new ChromeDriver(BrowserScreen.apply(opts))}.
     */
    public static ChromeOptions apply(ChromeOptions options) {
        if (options == null || isHeadless(options)) {
            return options;
        }
        String pos = secondScreenPosition();
        if (!pos.isEmpty()) {
            options.addArguments("--window-position=" + pos);
            System.out.println("[BrowserScreen] opening the browser on the second screen at " + pos
                    + " (-Dbrowser.screen=main keeps it on the main screen)");
        }
        return options;
    }

    /** "left,top" in Chrome screen coordinates, or "" when the browser should stay on the main screen. */
    public static String secondScreenPosition() {
        String pref = System.getProperty("browser.screen", System.getenv().getOrDefault("BROWSER_SCREEN", ""));
        if ("main".equalsIgnoreCase(pref.trim())
                || !System.getProperty("os.name", "").toLowerCase().contains("mac")) {
            return "";
        }
        String pos = cachedPosition;
        if (pos == null) {
            pos = detect();
            cachedPosition = pos;
        }
        return pos;
    }

    private static String detect() {
        try {
            Process p = new ProcessBuilder("osascript", "-l", "JavaScript", "-e", DETECT_JXA)
                    .redirectErrorStream(true).start();
            if (!p.waitFor(5, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return "";
            }
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            return out.matches("-?\\d+,-?\\d+") ? out : "";
        } catch (Exception e) {
            System.out.println("[BrowserScreen] second-screen detection skipped: " + e.getMessage());
            return "";
        }
    }

    private static boolean isHeadless(ChromeOptions options) {
        if ("true".equals(System.getProperty("headless"))) {
            return true;
        }
        Object chrome = options.asMap().get(ChromeOptions.CAPABILITY);
        if (chrome instanceof Map) {
            Object args = ((Map<?, ?>) chrome).get("args");
            if (args instanceof List) {
                for (Object a : (List<?>) args) {
                    if (String.valueOf(a).startsWith("--headless")) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}
