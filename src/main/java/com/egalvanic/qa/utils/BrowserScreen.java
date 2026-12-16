package com.egalvanic.qa.utils;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.openqa.selenium.chrome.ChromeOptions;

/**
 * Opens local, headed test browsers on the Mac's SECOND monitor when one is connected, so test
 * windows stop popping up over the main screen (repo owner request, 8 Dec 2026).
 *
 * <p>No effect when: not macOS (CI runs on Linux), the run is headless, only one screen is
 * connected, or {@code -Dbrowser.screen=main} / env {@code BROWSER_SCREEN=main}.
 *
 * <p>Detection failure (16 Dec 2026): the osascript probe can time out when several browsers start
 * at once, and the browser then opened over the main screen. The probe now gets 2 tries of 15 s, and
 * if both fail the last good answer is read from {@value #CACHE_FILE}, the file the Playwright runner
 * ({@code .playwright-mcp/runner/screen.js}) also writes. A failed probe with no cache file is not
 * cached, so the next browser in the same run tries again.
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
            + " Math.round(v.origin.x) + ',' + Math.round(m.size.height - (v.origin.y + v.size.height))"
            + " + ',' + Math.round(v.size.width) + ',' + Math.round(v.size.height) }";

    /** Last good detection, shared with the Playwright runner's screen.js. */
    static final String CACHE_FILE = "/tmp/pw-second-screen.json";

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
        if (pos != null) {
            return pos;
        }
        for (int attempt = 0; attempt < 2 && pos == null; attempt++) {
            pos = detect();
        }
        if (pos != null) {
            cachedPosition = pos;          // only a real answer is cached
            return pos;
        }
        String fromFile = readCacheFile();
        System.out.println("[BrowserScreen] second-screen detection failed; using the last known position "
                + (fromFile.isEmpty() ? "(none: main screen)" : fromFile) + " from " + CACHE_FILE);
        if (!fromFile.isEmpty()) {
            cachedPosition = fromFile;     // don't pay 2 x 15 s again for every browser in this run
        }
        return fromFile;
    }

    /** "left,top", "" when only one screen is connected, or null when the probe itself failed. */
    private static String detect() {
        try {
            Process p = new ProcessBuilder("osascript", "-l", "JavaScript", "-e", DETECT_JXA)
                    .redirectErrorStream(true).start();
            if (!p.waitFor(15, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return null;
            }
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            if (out.isEmpty()) {
                return "";                 // one screen: stay on the main screen
            }
            if (!out.matches("-?\\d+,-?\\d+,\\d+,\\d+")) {
                return null;
            }
            String[] n = out.split(",");
            writeCacheFile(n[0], n[1], n[2], n[3]);
            return n[0] + "," + n[1];
        } catch (Exception e) {
            System.out.println("[BrowserScreen] second-screen probe failed: " + e.getMessage());
            return null;
        }
    }

    /** Same shape screen.js writes: {"name","left","top","width","height"}. Best effort. */
    private static void writeCacheFile(String left, String top, String width, String height) {
        try {
            Files.write(Paths.get(CACHE_FILE), ("{\"name\":\"\",\"left\":" + left + ",\"top\":" + top
                    + ",\"width\":" + width + ",\"height\":" + height + "}").getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            // a missing cache only matters if a later probe fails
        }
    }

    /** "left,top" from the shared cache file, or "" when it is missing, says "none" or can't be read. */
    static String readCacheFile() {
        try {
            Path f = Paths.get(CACHE_FILE);
            if (!Files.isReadable(f)) {
                return "";
            }
            String json = new String(Files.readAllBytes(f), StandardCharsets.UTF_8);
            java.util.regex.Matcher left = java.util.regex.Pattern.compile("\"left\"\\s*:\\s*(-?\\d+)").matcher(json);
            java.util.regex.Matcher top = java.util.regex.Pattern.compile("\"top\"\\s*:\\s*(-?\\d+)").matcher(json);
            return left.find() && top.find() ? left.group(1) + "," + top.group(1) : "";
        } catch (Exception e) {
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
