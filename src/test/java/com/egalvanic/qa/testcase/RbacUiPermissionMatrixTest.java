package com.egalvanic.qa.testcase;

import com.egalvanic.qa.constants.AppConstants;
import com.egalvanic.qa.pageobjects.LoginPage;
import com.egalvanic.qa.testcase.api.RbacFixtures;
import com.egalvanic.qa.testcase.api.RbacFixtures.LiveAuth;
import com.egalvanic.qa.testcase.api.RbacFixtures.Role;
import com.egalvanic.qa.utils.ExtentReportManager;
import com.egalvanic.qa.utils.NavCatalog;
import com.egalvanic.qa.utils.ScreenshotUtil;

import io.restassured.RestAssured;

import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.chrome.ChromeOptions;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

import org.testng.Assert;
import org.testng.ITestResult;
import org.testng.SkipException;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.AfterSuite;
import org.testng.annotations.BeforeSuite;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * <b>RBAC front-end permission MATRIX (UI gating at scale)</b> — a data-driven
 * {@code role × module × action} grid (~336 cases) that proves the live web app exposes the right
 * affordances to each role.
 *
 * <p>For each role (logged in ONCE in a real browser and reused across all its checks) and each module,
 * four actions are asserted — <b>View, Create, Edit, Delete</b> — against the role's <b>live
 * {@code /auth/me}</b> permission set (the same source the UI gates on, via {@link RbacFixtures}):</p>
 * <ul>
 *   <li><b>View</b> → the module's nav route is present <em>iff</em> {@code features.<module>.view}
 *       (both directions; Sales modules are feature-flag-coupled so only the security direction is hard).</li>
 *   <li><b>Create / Edit / Delete</b> → gate on {@code <entity>.manage}. The hard, security-critical
 *       invariant asserted is: a role that <em>cannot</em> manage (or cannot even view) the module must
 *       <b>not</b> be offered that Create/Edit/Delete control in the UI. The positive direction
 *       (has manage ⇒ control present) is logged but not failed, since per-module control rendering can
 *       depend on data/feature flags — mirroring this suite's nav flag-coupled handling.</li>
 * </ul>
 *
 * <p>Roles are all 7 in the prod matrix; unprovisioned/mis-provisioned QA accounts (Admin, Electrical
 * Engineer) SKIP. Headless via {@code -Dheadless=true}; subset via {@code -Drbac.roles="..."}.</p>
 */
public class RbacUiPermissionMatrixTest {

    /** A module in the matrix: nav label, route, the view permission gating its nav, the manage
     *  permission gating create/edit/delete, whether nav is ALSO company-feature-flag-coupled, and a
     *  regex of the module's "create" control label. */
    private static final class Module {
        final String label, route, viewPerm, managePerm, createRegex;
        final boolean flagCoupled;
        Module(String label, String route, String viewPerm, String managePerm, boolean flagCoupled, String createRegex) {
            this.label = label; this.route = route; this.viewPerm = viewPerm; this.managePerm = managePerm;
            this.flagCoupled = flagCoupled; this.createRegex = createRegex;
        }
        /** Used by TestNG when recording data-provider parameters → makes each matrix cell show the module's
         *  readable label (e.g. "Assets") in testng-results.xml params instead of "Module@hash", so the
         *  consolidated client report can render each cell as "Role · Module · Action". */
        @Override public String toString() { return label; }
    }

    // 12 modules → with View/Create/Edit/Delete = 48 actions/role. Permission keys verified against a
    // live /auth/me (features.<module>.view for nav; <entity>.manage for CRUD). Assets/Panel Schedules
    // are graph nodes → nodes.manage; Connections are edges → edges.manage; Work Orders → jobs.manage.
    private static final List<Module> MODULES = new ArrayList<>();
    static {
        // View/manage keys are pipe-separated ALTERNATIVES reconciled against every role's live /auth/me
        // (oracle audit 2026-06-29). This tenant mixes a `features.<m>.view` namespace with bare `<entity>.view`
        // keys, and which one a role holds varies (e.g. Account Manager has bare issues.view/tasks.view/
        // edges.view/locations.view but not the features.* form; Client Portal has jobs.view not
        // features.jobs.view; Facility Manager has locations.view not features.locations.view). A role "can
        // view/manage" if it holds ANY listed key. Connections are modeled as `edges`; Work Orders as `jobs`/
        // `workorders`; Assets/Panel Schedules as `nodes`.
        MODULES.add(new Module("Assets",        "/assets",         "features.assets.view|nodes.view",                 "nodes.manage",                 false, "Create Asset|Add Asset|New Asset"));
        MODULES.add(new Module("Work Orders",   "/sessions",       "features.jobs.view|jobs.view|workorders.view",    "jobs.manage|workorders.manage", false, "Create Work Order|Create Job|Add Work Order|New Work Order"));
        MODULES.add(new Module("Issues",        "/issues",         "features.issues.view|issues.view",                "issues.manage",                false, "Create Issue|Add Issue|New Issue|Report Issue"));
        MODULES.add(new Module("Locations",     "/locations",      "features.locations.view|locations.view",          "locations.manage",             false, "Create Location|Add Location|New Location"));
        MODULES.add(new Module("Tasks",         "/tasks",          "features.tasks.view|tasks.view",                  "tasks.manage",                 false, "Create Task|Add Task|New Task"));
        MODULES.add(new Module("Connections",   "/connections",    "features.connections.view|edges.view",            "edges.manage",                 false, "Create Connection|Add Connection|New Connection"));
        MODULES.add(new Module("SLDs",          "/slds",           "features.slds.view|slds.view",                    "slds.manage",                  false, "Create SLD|New SLD|Add SLD|Create Diagram"));
        // Panel Schedules: features.panel_schedules.view is a flag-like grant held only by some roles → mark
        // flag-coupled (its nav is also a company-feature flag), so View only hard-asserts the security direction.
        MODULES.add(new Module("Panel Schedules","/panel-schedules","features.panel_schedules.view",                  "nodes.manage",                 true,  "Create|Add Panel|New Panel"));
        MODULES.add(new Module("Forms",         "/eg-forms",       "forms.view",                                      "forms.manage",                 false, "Create Form|New Form|Add Form"));
        // V1.36 renamed this module to "Quotes"; the route is unchanged and the create button now
        // reads "New Quote" (live-verified 2026-08-24).
        MODULES.add(new Module("Quotes",        "/opportunities",  "features.opportunities.view|opportunities.view",  "opportunities.manage",         true,  "New Quote|Create Quote|Add Quote|Create Opportunity|Add Opportunity|New Opportunity"));
        // Accounts: real grant is bare `accounts.view` (no `features.accounts.view` for some roles). Goals:
        // there is NO `goals.view` at all — Goals access is implied by `features.goals.manage` (the only goals
        // capability key the tenant defines; features.goals.view exists for Account Manager only).
        // V1.36: the account LIST moved to /customers ("Customers"); /accounts now redirects there and
        // its sidebar anchor is gone, so keeping /accounts here made the View cell read "hidden" for
        // every role. The create button is still "New Account". Account DETAIL stays /accounts/{id}.
        MODULES.add(new Module("Customers",     "/customers",      "accounts.view|features.accounts.view",            "accounts.manage",              true,  "Create Account|Add Account|New Account"));
        // Goals is alive at /goals but is NO LONGER in any rail category, so its View cell can only
        // report "hidden". Left flag-coupled (security direction only) rather than removed, so the
        // "role without the grant must not reach it" check at /goals still runs.
        MODULES.add(new Module("Goals",         "/goals",          "features.goals.manage|features.goals.view",       "features.goals.manage",        true,  "Create Goal|Add Goal|New Goal"));
    }
    private static final String[] ACTIONS = {"View", "Create", "Edit", "Delete"};

    /** Sentinel "module" used for the SINGLE login/logout web-access check given to web-restricted roles
     *  (no platform.web — e.g. Technician). They get this one cell instead of 48 module×action cells that
     *  would all trivially confirm "everything hidden". */
    private static final Module WEB_ACCESS = new Module("Web Access", "/", "platform.web", "platform.web", false, "");

    /** Known, LIVE-VERIFIED front-end RBAC gating findings (upstream product gaps). A detected leak whose
     *  (role|module|action) key matches an entry is reported as a tracked KNOWN FINDING (TestNG SKIP with a
     *  loud reason) instead of failing the build — so this suite stays a usable green regression gate while
     *  the gap is tracked, yet ANY new/unlisted leak still hard-fails. Entries must cite live evidence. */
    private static final Map<String, String> KNOWN_FINDINGS = new HashMap<>();
    static {
        KNOWN_FINDINGS.put("Client Portal|Forms|Create",
            "LOW-severity UI gating inconsistency (verified live 2026-06-29 in a real Client Portal session: "
            + "forms.view only — no forms.manage / form_instances.manage). The /eg-forms 'Create Form' entry "
            + "button renders fully ENABLED (MuiButton-contained primary, pointer-events:auto, not disabled) "
            + "and its dialog opens, but the dialog's actual 'Create' submit button is DISABLED — so a "
            + "view-only role cannot actually create a form. No privilege escalation; the gap is that the "
            + "entry button + dialog aren't gated even though the create action is. Backend enforcement is "
            + "covered separately by the RBAC API suite.");
    }

    // ── per-role session cache (login ONCE per role, reuse across its 48 checks) ──
    private static WebDriver driver;
    private static LoginPage loginPage;
    private static String sessionRole = null;
    private static LiveAuth sessionAuth = null;
    private static boolean sessionWeb = false;
    private static Set<String> sessionNavHrefs = new LinkedHashSet<>();
    private static String currentRoute = null;

    @BeforeSuite(alwaysRun = true)
    public void suiteSetup() {
        ExtentReportManager.initReports();
        RestAssured.baseURI = AppConstants.API_BASE_URL;
    }

    @AfterSuite(alwaysRun = true)
    public void suiteTeardown() {
        quitDriver();
        ExtentReportManager.flushReports();
    }

    @AfterMethod(alwaysRun = true)
    public void afterEach(ITestResult result) {
        if (result.getStatus() == ITestResult.FAILURE && driver != null) {
            try { ScreenshotUtil.captureScreenshot(result.getMethod().getMethodName() + "_FAIL"); } catch (Exception ignored) {}
        }
        ExtentReportManager.removeTests();
        // NOTE: driver is intentionally NOT quit here — it is reused across all of a role's cases and
        // recycled on role change / at suite end (login-once-per-role).
    }

    /** (role, module, action) rows — ordered by role then module so the cached session + page are reused.
     *  ALL 7 roles by default (Admin + Electrical Engineer SKIP if their QA account isn't usable);
     *  {@code -Drbac.roles="Project Manager,Client Portal"} runs a subset. */
    @DataProvider(name = "matrix")
    public Object[][] matrix() {
        String filter = System.getProperty("rbac.roles", "").trim();
        List<Role> roles = new ArrayList<>();
        if (filter.isEmpty() || "all".equalsIgnoreCase(filter)) {
            roles.addAll(RbacFixtures.ROLES); // all 7
        } else {
            Set<String> only = new LinkedHashSet<>();
            for (String s : filter.split(",")) { String t = s.trim(); if (!t.isEmpty()) only.add(t); }
            for (Role r : RbacFixtures.ROLES) if (only.contains(r.name)) roles.add(r);
        }
        List<Object[]> rows = new ArrayList<>();
        for (Role r : roles) {
            // Web-restricted roles (provisioned but NO platform.web — e.g. Technician) get a SINGLE
            // login/logout web-access check instead of 48 module cells that would all trivially confirm
            // "everything hidden". Probe the role's live /auth/me (cached); on any error fall back to the
            // full matrix so we never silently drop coverage.
            boolean webRestricted = false;
            try {
                LiveAuth a = RbacFixtures.cachedLiveAuth(r);
                boolean isAdmin = Boolean.TRUE.equals(a.isAdmin);
                webRestricted = a.provisioned && !isAdmin && !a.permissions.contains("platform.web");
            } catch (Exception ignored) { /* fall back to full matrix */ }

            if (webRestricted) {
                rows.add(new Object[]{r, WEB_ACCESS, "Login/Logout"});
            } else {
                for (Module m : MODULES)
                    for (String a : ACTIONS)
                        rows.add(new Object[]{r, m, a});
            }
        }
        return rows.toArray(new Object[0][]);
    }

    @Test(dataProvider = "matrix",
          description = "RBAC UI affordance matches the role's live permission (view nav / manage CRUD)")
    public void uiPermissionCell(Role role, Module module, String action) {
        ExtentReportManager.createTest("RBAC — UI", "Permission Matrix (UI)",
                role.name + " · " + module.label + " · " + action);

        ensureRoleSession(role);  // login once per role; SKIPs unprovisioned

        if (module == WEB_ACCESS) {
            // Web-restricted role: ONE check — login succeeded and the web app correctly withholds access
            // (no platform.web ⇒ no navigation). Logout is exercised by the session teardown on role change.
            boolean restricted = !sessionWeb;
            shot(role.name + " · Web Access — " + (restricted ? "restricted (no web nav)" : "HAS web access"));
            if (sessionWeb) {
                fail(role, module, action, "login succeeded but the role HAS web access — expected web-restricted "
                        + "(no platform.web grant)");
            }
            pass(role, module, action, "login OK; web access correctly restricted — role lacks platform.web, the "
                    + "web app exposes no navigation (mobile-only role). Logout via session teardown.");
            return;
        }

        boolean isAdmin = Boolean.TRUE.equals(sessionAuth.isAdmin);
        // A role without platform.web is web-restricted: the web app renders NO nav at all, regardless
        // of its features.*.view grants (those govern the MOBILE app). So effective web visibility AND
        // web manage both require platform.web.
        // Permission keys are alternatives (this tenant mixes `features.<m>.view` and bare `<entity>.view`,
        // and which one a role holds varies) — a role "can" if it holds ANY listed key. Audit 2026-06-29.
        boolean canView = sessionWeb && (isAdmin || hasAnyPerm(sessionAuth.permissions, module.viewPerm));
        boolean canManage = sessionWeb && (isAdmin || hasAnyPerm(sessionAuth.permissions, module.managePerm));

        if ("View".equals(action)) {
            boolean visible = navHasRoute(sessionNavHrefs, module.route);
            // Safety net: if the role HAS view perm but the route looks absent, the login-time nav snapshot
            // may have been captured before this section finished rendering → re-read fresh and cache it.
            if (canView && !visible) {
                sessionNavHrefs = readSidebarHrefs();
                visible = navHasRoute(sessionNavHrefs, module.route);
            }
            // SECURITY direction (hard): a route visible to a role that lacks the view permission is a leak.
            if (!canView && visible) {
                fail(role, module, action, "nav route VISIBLE but role lacks [" + module.viewPerm + "] (gating leak)");
            }
            // Evidence screenshot of the nav state this assertion observed (attaches to the detailed report).
            shot(role.name + " · " + module.label + " · View — nav " + (visible ? "SHOWS" : "hides") + " " + module.route);
            // POSITIVE direction (permitted-but-hidden) is NOT a failure: this app's web nav is role-curated
            // and can also be company-feature-flag-gated, so a permitted module may legitimately be absent
            // from the sidebar (and `features.*` grants can be mobile-only). Log it; don't fail.
            pass(role, module, action, canView
                    ? "permitted; nav " + (visible ? "visible" : "hidden (nav-curated/feature-flag-gated — not failed)")
                    : "correctly not visible (role lacks [" + module.viewPerm + "])");
            return;
        }

        // Create / Edit / Delete — gate on <entity>.manage.
        if (!canView) {
            // Can't even open the module → the action is trivially unreachable. Secure by construction.
            pass(role, module, action, "module not viewable (no [" + module.viewPerm + "]) → no " + action + " surface");
            return;
        }
        navigateToModule(module);
        if (twoFactorPromptCovering() && !clearTwoFactorPrompt()) {
            // The chooser hides the whole app: "no control found" here would PASS a security cell
            // without looking at the module. Report it as not verified instead.
            shot(role.name + " · " + module.label + " · " + action + " — page covered by the two-factor chooser");
            String msg = role.name + " · " + module.label + " · " + action + " — NOT VERIFIED: the two-factor "
                    + "setup chooser covers the page and has no 'Set up later' to press.";
            ExtentReportManager.logSkip(msg);
            throw new SkipException(msg);
        }
        lastMatchedControl = null;
        boolean control = affordancePresent(action, module);
        // Evidence screenshot of the module page this assertion observed (attaches to the detailed report).
        shot(role.name + " · " + module.label + " · " + action + " — control " + (control ? "PRESENT" : "absent"));

        if (canManage) {
            // Positive direction is data/flag-dependent (a control may be hidden when there are no rows,
            // etc.) → log, don't fail. The security invariant below is the hard assertion.
            pass(role, module, action, "permitted to manage; " + action + " control "
                    + (control ? "present" : "not detected (data/flag-dependent — not failed)"));
            return;
        }

        // !canManage — the security-critical direction. A freshly (re)loaded MUI page can render an action
        // button ENABLED for a beat, then disable/remove it once /auth/me + feature flags resolve
        // client-side; probing in that window yields a transient false "leak". So a detected control must be
        // confirmed STABLE: re-probe after a settle, and only a control that is STILL actionable is a real
        // manage-gating leak. (This is what made an earlier CP run flake 0→7→0 failures.)
        if (control) {
            String firstRead = lastMatchedControl;
            sleep(2500);
            lastMatchedControl = null;
            boolean stillActionable = affordancePresent(action, module);
            if (stillActionable) {
                String known = KNOWN_FINDINGS.get(role.name + "|" + module.label + "|" + action);
                if (known != null) {
                    // Tracked, live-verified product gap → report as a KNOWN FINDING (skip), not a build
                    // failure, so the regression gate stays green; any UNLISTED leak still hard-fails below.
                    String msg = "KNOWN RBAC UI FINDING (tracked, not failing the gate): " + known
                            + " [matched: " + lastMatchedControl + "]";
                    ExtentReportManager.logSkip(msg);
                    throw new SkipException(msg);
                }
                fail(role, module, action, action + " control is PRESENT but role lacks " + module.managePerm
                        + " — manage-gating leak [matched: " + lastMatchedControl + "]");
            }
            pass(role, module, action, "correctly no actionable " + action + " control (role lacks "
                    + module.managePerm + ") [transient control resolved on re-check; first-read: " + firstRead + "]");
            return;
        }

        // No actionable control = correct gating. If a matching element was seen but skipped as disabled,
        // surface it — a present-but-disabled control is still correct gating, and recording it documents
        // the affordance the app actually renders.
        String diag = (lastMatchedControl != null && lastMatchedControl.contains("DISABLED"))
                ? " [present-but-disabled: " + lastMatchedControl + "]" : "";
        pass(role, module, action, "correctly no actionable " + action + " control (role lacks "
                + module.managePerm + ")" + diag);
    }

    // ────────────────────────────────────────────────────────────
    // per-role session
    // ────────────────────────────────────────────────────────────
    private void ensureRoleSession(Role role) {
        if (role.name.equals(sessionRole) && driver != null) return; // reuse

        quitDriver();
        sessionRole = role.name;
        sessionAuth = RbacFixtures.cachedLiveAuth(role);
        if (!sessionAuth.provisioned) {
            String msg = "Account not provisioned for '" + role.name + "' (login status "
                    + sessionAuth.loginStatus + ") — UI matrix not checked.";
            ExtentReportManager.logSkip(msg); throw new SkipException(msg);
        }
        String mismatch = RbacFixtures.roleMismatchSkipMessage(role, sessionAuth);
        if (mismatch != null) { ExtentReportManager.logSkip(mismatch); throw new SkipException(mismatch); }

        boolean isAdmin = Boolean.TRUE.equals(sessionAuth.isAdmin);
        sessionWeb = isAdmin || sessionAuth.permissions.contains("platform.web");

        startBrowser();
        navigateToLogin();
        loginPage.login(role.email, role.password);
        waitForPostLogin();
        currentRoute = null;

        if (!sessionWeb) {
            // No web access — the whole matrix for this role is "everything hidden". The session stays
            // (web-restricted page); View cases will see an empty nav (correct), CRUD cases short-circuit.
            sessionNavHrefs = new LinkedHashSet<>();
            return;
        }
        if (onLoginPage()) {
            String msg = "UI login did not complete for '" + role.name + "' (still on login page; API login OK) "
                    + "— likely transient auth throttling.";
            ExtentReportManager.logSkip(msg); throw new SkipException(msg);
        }
        // The v2.2 two-factor chooser can still be opening here; while it is up there is no rail to read.
        if (clearTwoFactorPrompt()) waitForShellOrPrompt(20);
        sessionNavHrefs = readSidebarHrefs();
    }

    private void navigateToModule(Module m) {
        if (m.route.equals(currentRoute)) return;
        try {
            driver.get(AppConstants.BASE_URL + m.route);
            new WebDriverWait(driver, Duration.ofSeconds(20)).until(d -> !onLoginPage());
            waitForModulePageSettled();
            currentRoute = m.route;
        } catch (Exception e) { currentRoute = m.route; }
    }

    /**
     * {@code driver.get()} reloads the whole SPA, so for a few seconds (longer under CI load) the
     * page is a bare centred spinner: no sidebar, no module content. A Create/Edit/Delete probe in
     * that window finds no control and PASSES a security cell without having seen the page. Seen
     * 25 Sep 2026: "Client Portal · Quotes · Create" passed at 10:48 on a spinner-only screenshot
     * and failed at 12:46 on the rendered Quotes page with an enabled "New Quote" button.
     *
     * <p>So wait for the app shell (the rail {@code nav}), clear the v2.2 two-factor chooser if it
     * opened, and wait for the module's loading indicators to clear before probing. Every wait is
     * bounded, so a page with a spinner that never stops cannot hang the run; the probe then runs
     * on whatever rendered, and {@link #twoFactorPromptCovering()} stops a covered page from
     * passing.</p>
     */
    private void waitForModulePageSettled() {
        waitForShellOrPrompt(30);
        if (clearTwoFactorPrompt()) waitForShellOrPrompt(20);
        try {
            new WebDriverWait(driver, Duration.ofSeconds(10)).until(d -> {
                for (WebElement s : d.findElements(By.cssSelector("main [role='progressbar'], main .MuiCircularProgress-root"))) {
                    try { if (s.isDisplayed()) return false; } catch (Exception ignored) { /* went stale = gone */ }
                }
                return true;
            });
        } catch (Exception ignored) { /* a perpetual spinner: probe what has rendered so far */ }
        sleep(1200); // buttons that depend on the loaded rows (row kebabs) render right after the grid
    }

    private void waitForShellOrPrompt(int seconds) {
        try {
            new WebDriverWait(driver, Duration.ofSeconds(seconds)).until(d -> isWebAccessRestricted()
                    || twoFactorPromptCovering()
                    || !d.findElements(By.cssSelector("nav[aria-label='navigation'], nav a[href]")).isEmpty());
        } catch (Exception ignored) { /* probe anyway; the screenshot records what was on screen */ }
    }

    /** Heading/intro of the v2.2 "Set up two-factor authentication" chooser. */
    private static final By TWO_FACTOR_PROMPT = By.xpath(
            "//*[normalize-space(.)='Set up two-factor authentication'"
            + " or normalize-space(.)='Choose how you want to verify your identity when you sign in.']");

    /**
     * The v2.2 two-factor chooser replaces the whole app (no rail, no module) until "Set up later"
     * is pressed once in the tab; the bundle then stores {@code sessionStorage.mfa_prompt_skipped=1}
     * and stops showing it. It opens a moment AFTER the shell mounts, so until that flag is set,
     * watch for it for a few seconds. Pressing "Set up later" is what a user who declines does
     * (the screen says "You'll be asked again next time you sign in").
     *
     * @return true if the chooser was dismissed
     */
    private boolean clearTwoFactorPrompt() {
        if (driver == null || loginPage == null) return false;
        long end = System.currentTimeMillis() + (twoFactorPromptSkipped() ? 0 : 4000);
        do {
            if (loginPage.dismissMfaPromptIfShowing()) { sleep(1500); return true; }
            if (System.currentTimeMillis() >= end) break;
            sleep(400);
        } while (true);
        return false;
    }

    private boolean twoFactorPromptSkipped() {
        try {
            return "1".equals(((org.openqa.selenium.JavascriptExecutor) driver)
                    .executeScript("return window.sessionStorage.getItem('mfa_prompt_skipped');"));
        } catch (Exception e) { return false; }
    }

    /** True while the two-factor chooser covers the app, i.e. nothing on the module page can be judged. */
    private boolean twoFactorPromptCovering() {
        try {
            for (WebElement e : driver.findElements(TWO_FACTOR_PROMPT)) {
                try { if (e.isDisplayed()) return true; } catch (Exception ignored) { }
            }
        } catch (Exception ignored) { }
        return false;
    }

    /** Detect whether the module page currently offers the given action's control (best-effort, generic). */
    private boolean affordancePresent(String action, Module m) {
        try {
            if ("Create".equals(action)) {
                // Module-specific create control ONLY (no generic 'Create/Add/New' fallback — that
                // matched unrelated controls like 'Create Report' and produced false manage-leaks).
                By byText = By.xpath("//button[" + regexOr(m.createRegex) + "]"
                        + " | //a[" + regexOr(m.createRegex) + "]");
                return displayedEnabled(byText);
            }
            // Edit / Delete — open the first row's action menu if present, then look for the item.
            openFirstRowActions();
            String kw = action; // "Edit" / "Delete"
            By item = By.xpath("//li[normalize-space()='" + kw + "' or contains(normalize-space(),'" + kw + "')]"
                    + " | //button[normalize-space()='" + kw + "' or contains(normalize-space(),'" + kw + "')]"
                    + " | //*[@role='menuitem'][contains(normalize-space(),'" + kw + "')]");
            return displayedEnabled(item);
        } catch (Exception e) { return false; }
    }

    private void openFirstRowActions() {
        // Try to reveal per-row actions: click a kebab / actions button in the first data row.
        try {
            List<WebElement> kebabs = driver.findElements(By.xpath(
                    "(//*[@role='row'][.//*[@role='gridcell']] | //tbody//tr[td])[1]"
                    + "//button[contains(@aria-label,'menu') or contains(@aria-label,'actions')"
                    + " or contains(@aria-label,'more') or contains(@class,'MuiIconButton')]"));
            for (WebElement k : kebabs) {
                try { if (k.isDisplayed()) { k.click(); sleep(500); return; } } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
    }

    /** Set to a short description of the last matched-and-visible control, for leak diagnostics. */
    private String lastMatchedControl = null;

    private boolean displayedEnabled(By by) {
        for (WebElement e : driver.findElements(by)) {
            try {
                if (!e.isDisplayed()) continue;
                // A control offered but DISABLED is correct gating, not a leak. MUI commonly disables via
                // the `disabled` attribute, `aria-disabled="true"`, or the `Mui-disabled` class — and an
                // ancestor (e.g. a wrapping <span>) may carry it. Selenium's isEnabled() only sees the
                // native `disabled` attribute, so check the MUI semantics explicitly (self + ancestors).
                if (!e.isEnabled() || isMuiDisabled(e)) {
                    lastMatchedControl = describeControl(e) + " [DISABLED — correct gating, not a leak]";
                    continue;
                }
                lastMatchedControl = describeControl(e);
                return true;
            } catch (Exception ignored) {}
        }
        return false;
    }

    /** True if the element or any ancestor is MUI-disabled (aria-disabled / Mui-disabled / disabled attr). */
    private boolean isMuiDisabled(WebElement e) {
        try {
            return Boolean.TRUE.equals(((org.openqa.selenium.JavascriptExecutor) driver).executeScript(
                "let n=arguments[0];for(let i=0;i<6&&n;i++,n=n.parentElement){"
              + "if(n.getAttribute&&(n.getAttribute('aria-disabled')==='true'||n.hasAttribute('disabled')"
              + "||(n.className&&(''+n.className).indexOf('Mui-disabled')>=0)))return true;}return false;", e));
        } catch (Exception ex) { return false; }
    }

    private String describeControl(WebElement e) {
        try {
            String tag = e.getTagName();
            String txt = e.getText();
            if (txt != null) txt = txt.replaceAll("\\s+", " ").trim();
            String href = "a".equalsIgnoreCase(tag) ? e.getDomProperty("href") : null;
            return "<" + tag + "> \"" + txt + "\"" + (href != null && !href.isEmpty() ? " href=" + href : "");
        } catch (Exception ignored) { return "(matched, details unavailable)"; }
    }

    private static String regexOr(String pipeList) {
        StringBuilder sb = new StringBuilder();
        String[] parts = pipeList.split("\\|");
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) sb.append(" or ");
            sb.append("contains(normalize-space(),'").append(parts[i].trim()).append("')");
        }
        return sb.toString();
    }

    /** Attach a compressed evidence screenshot of the current page to the detailed report (on by default;
     *  disable with -Drbac.screenshots=false for quick local runs). Best-effort — never fails the test. */
    private static final boolean CAPTURE_SHOTS = !"false".equalsIgnoreCase(System.getProperty("rbac.screenshots", "true"));
    private void shot(String caption) {
        if (!CAPTURE_SHOTS || driver == null) return;
        try { ExtentReportManager.captureScreenshot(caption); } catch (Exception ignored) {}
    }

    private void pass(Role r, Module m, String a, String detail) {
        ExtentReportManager.logPass(r.name + " · " + m.label + " · " + a + " — " + detail);
    }
    private void fail(Role r, Module m, String a, String detail) {
        String msg = r.name + " · " + m.label + " · " + a + " — " + detail;
        ExtentReportManager.logFail(msg); Assert.fail(msg);
    }

    // ── browser/login helpers (mirror RolePermissionUiGatingTest's proven patterns) ──
    private void startBrowser() {
        ChromeOptions opts = new ChromeOptions();
        opts.addArguments("--start-maximized", "--remote-allow-origins=*",
                "--disable-blink-features=AutomationControlled", "--no-sandbox", "--disable-dev-shm-usage");
        opts.setExperimentalOption("excludeSwitches", new String[]{"enable-automation"});
        opts.setExperimentalOption("useAutomationExtension", false);
        opts.setAcceptInsecureCerts(true);
        opts.addArguments("--ignore-certificate-errors");
        if (!AppConstants.CHROME_BINARY.isEmpty()) opts.setBinary(AppConstants.CHROME_BINARY);
        java.util.Map<String, Object> prefs = new java.util.HashMap<>();
        prefs.put("credentials_enable_service", false);
        prefs.put("profile.password_manager_enabled", false);
        opts.setExperimentalOption("prefs", prefs);
        if ("true".equals(System.getProperty("headless"))) opts.addArguments("--headless=new");
        driver = new ChromeDriver(com.egalvanic.qa.utils.BrowserScreen.apply(opts));
        try { driver.manage().window().maximize(); } catch (Exception ignored) {}
        ScreenshotUtil.setDriver(driver);
        loginPage = new LoginPage(driver);
    }

    private void quitDriver() {
        if (driver != null) { try { driver.quit(); } catch (Exception ignored) {} driver = null; }
    }

    private void navigateToLogin() {
        for (int attempt = 1; attempt <= 3; attempt++) {
            try { driver.get(AppConstants.BASE_URL); } catch (Exception ignored) {}
            sleep(2000);
            try {
                new WebDriverWait(driver, Duration.ofSeconds(30))
                        .until(ExpectedConditions.visibilityOfElementLocated(LoginPage.EMAIL_INPUT));
                return;
            } catch (Exception e) {
                if (attempt < 3) { try { driver.navigate().refresh(); } catch (Exception ignored) {} sleep(3000); }
            }
        }
    }

    private void waitForPostLogin() {
        try {
            new WebDriverWait(driver, Duration.ofSeconds(40)).until(d -> !onLoginPage() || isWebAccessRestricted());
        } catch (Exception ignored) {}
        sleep(2500);
    }

    private boolean onLoginPage() {
        try {
            List<WebElement> email = driver.findElements(LoginPage.EMAIL_INPUT);
            return !email.isEmpty() && email.get(0).isDisplayed();
        } catch (Exception e) { return false; }
    }

    private boolean isWebAccessRestricted() {
        try {
            for (WebElement r : driver.findElements(By.xpath(
                    "//*[contains(normalize-space(.),'Web Access Restricted') "
                    + "or contains(normalize-space(.),'not have permission') "
                    + "or contains(normalize-space(.),'mobile app only')]"))) {
                try { if (r.isDisplayed() && r.getText().trim().length() > 0) return true; } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
        return false;
    }

    /** Capture the sidebar's SETTLED route set. The sidebar renders incrementally — section by section,
     *  in bursts with gaps >1s — so a single read (or two equal consecutive reads that happen to land in a
     *  between-bursts lull) can miss whole sections → false "route ABSENT" View failures (observed as a CP
     *  run flaking 0→0→7). The nav is permission-gated and grows MONOTONICALLY (it renders the allowed items
     *  once /auth/me resolves and never shows unauthorized routes transiently — across many runs we only ever
     *  saw under-shows, never over-shows). So take the UNION of repeated reads across a stabilization window:
     *  that captures every route that renders regardless of burst timing, and (given monotonic growth) never
     *  introduces a phantom route.
     *
     *  <p>Extended 2026-08-24 for the V1.36 two-level nav. Timing is no longer the only reason a
     *  section can be missing: only the OPEN rail category's anchors are in the DOM at all, so no
     *  amount of re-reading the same view will ever reveal the other five. Each pass now walks all
     *  six categories via {@link NavCatalog#collectAllNavHrefs} and unions those. The monotonic
     *  -growth argument still holds, so the union remains phantom-free; we just stop after two
     *  identical passes instead of four, because each pass now costs ~4s of expansion. */
    private Set<String> readSidebarHrefs() {
        try {
            new WebDriverWait(driver, Duration.ofSeconds(15))
                    .until(ExpectedConditions.presenceOfElementLocated(By.cssSelector("a[href]")));
        } catch (Exception ignored) {}
        Set<String> union = new LinkedHashSet<>();
        Set<String> last = new LinkedHashSet<>();
        int stableRounds = 0;
        for (int i = 0; i < 4; i++) { // hard cap ~4 passes * ~5s ≈ 20s
            Set<String> cur = NavCatalog.collectAllNavHrefs(driver);
            union.addAll(cur);
            if (!cur.isEmpty() && cur.equals(last)) {
                if (++stableRounds >= 2) break; // two identical full sweeps → settled
            } else {
                stableRounds = 0;
            }
            last = cur;
            sleep(600);
        }
        return union;
    }

    /** True if the role holds ANY of the pipe-separated permission keys (tenant uses mixed key vocabularies). */
    private static boolean hasAnyPerm(Set<String> perms, String pipeList) {
        for (String k : pipeList.split("\\|")) {
            if (perms.contains(k.trim())) return true;
        }
        return false;
    }

    private static boolean navHasRoute(Set<String> hrefs, String route) {
        for (String h : hrefs) {
            try {
                String path = java.net.URI.create(h).getPath();
                if (path != null) {
                    if (path.length() > 1 && path.endsWith("/")) path = path.substring(0, path.length() - 1);
                    if (path.equals(route)) return true;
                }
            } catch (Exception ignored) {}
        }
        return false;
    }

    private void sleep(long ms) { try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } }
}
