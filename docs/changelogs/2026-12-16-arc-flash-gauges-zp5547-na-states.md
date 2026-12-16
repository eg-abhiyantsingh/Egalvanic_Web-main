# Arc Flash tests: read ZP-5547's "N/A" / "No Data" gauges correctly

- **Date:** 16 Dec 2026, 10:13–12:06 IST
- **Task:** "ZP-5547 — I hope this is not impacting anywhere." This covers impact gap 2: the Arc Flash Selenium suite had not run since 21 Nov.
- **Commit:** `317acc09` on `main`
- **Related bug filed:** [ZP-5832](https://egalvanic.atlassian.net/browse/ZP-5832). It came from impact gap 1, the SLD view badge; see the end of this file.

## What changed in the app (ZP-5547, on QA since 10 Dec)

The Arc Flash Readiness › Overview page has three gauges:
- Asset Details
- Source/Target Connections
- Connection Details

Before ZP-5547, these always showed a percentage. When nothing needed scoring, they showed **100%**, and the customer said that was misleading.

Now a gauge can show one of three things:

| Gauge | Score | No-score state |
|---|---|---|
| Asset Details | NN% | "No Data" when there are no assets |
| Source/Target | NN% | "N/A" + "No asset here requires a source connection.", or "No Data" when there are no assets |
| Connection Details | NN% | "N/A" + "None of the N connection(s) here has required details, so there is nothing to score.", "No Data" + "No connections here.", or "No Data" with no assets |

The Source Connection Status card on the Source/Target tab changed the same way. It shows "N/A" with no "Complete" caption, where it used to show "100% Complete".

## The problem we found in our tests

The old `ArcFlashPage.getOverviewGauges()` worked like this:
1. Find the gauge title.
2. Walk up to 5 parent elements.
3. Take the **first** `NN%` text it finds.

On an "N/A" gauge there is no percentage inside it. So the walk kept going up into the row that holds all three gauges, and took the **neighbouring gauge's** percentage.

The tests did not fail. They passed while reading wrong numbers:
- The baseline run of AFE_08 logged `Connection Details=18%`. The screen actually showed `N/A`, and 18% was the Asset Details value.
- A live probe of 24 QA sites found the same thing: `N/A` was read as 100% on one site and 19% on another.
- On a site with no assets, all three gauges show "No Data". The old reader returned an empty list.

This is why a quiet pass is dangerous: it is not the same as a correct pass.

## Code changes

### `src/main/java/com/egalvanic/qa/pageobjects/ArcFlashPage.java`

- **`getOverviewGauges()`** now finds each gauge by its structure.
  - The gauge is the nearest parent of the title that holds exactly one ring (MUI `CircularProgress`).
  - It returns the ring's centre text as shown, plus the note under the ring if there is one: `Label=VALUE` or `Label=VALUE | note`.
  - If the walk reaches the row of three gauges, it stops. It can no longer take a neighbour's value.
- **New constants** hold the documented states and notes, so the tests and the reader use the same wording.
- **`gaugeReadingProblem(String)`** checks one reading. It returns why the reading is invalid, or `null` if it is valid. For example:
  - "N/A" without its note is invalid.
  - A score with a note is invalid.
  - Over 100% is invalid.
- **`overviewGaugeProblems(List)`** checks the whole row. There must be exactly 3 gauges, each label once, and every reading must be valid. The gauges must also agree with each other, because they cover the same assets. For example, Asset Details shows "No Data" exactly when Source/Target does.
- **`waitForOverviewGauges()`** waits for "No Data" on all three to hold for about 3 polls. A brief empty render while the page loads is then not taken as an empty site.
- **`getSourceSummaryScore()`** is new. It reads the Source Connection Status card as `{value, caption}`, for example `{"16%","Complete"}` or `{"N/A",""}`.

### Tests

- **`ArcFlashTestNG`**
  - AF_08 now uses `overviewGaugeProblems()` in place of the `\d{1,3}%` check. It still requires 3 gauges and all 3 labels.
  - AF_11 (Engineering Mode off and on) and AF_15 (after refresh) also validate the gauge states.
- **`ArcFlashConnectionsTestNG` AFC_05**
  - If 0 assets require a source, the card must read exactly "N/A" with no caption.
  - Otherwise it must read `NN% Complete`, where NN = round(connected / require × 100). This check is new and stricter. Live QA data: 21/129 gives 16%.
- **`ArcFlashEngineeringE2ETestNG` AFE_08** and the role-switch check in **`ArcFlashPlatformTestNG`** also validate the gauge states.

## Proof that it works

| Run (QA, headed) | Result |
|---|---|
| Offline self-check against a copy of the new gauge HTML | 22/22. It accepts the 5 valid combinations and rejects 10 broken ones, and it shows the old reader taking a neighbour's % |
| Live probe, 24 QA-DEMO sites | 23 usable readings, all valid; 8 N/A, 5 "No Data + No connections here.", 7 all "No Data", 3 scored |
| ArcFlashTestNG, final code (12:01–12:05) | **16/16 pass** |
| ArcFlashConnectionsTestNG | 9/9 pass |
| Platform + EngineeringE2E | Same 5 failures as the baseline run, none from ZP-5547 (see below) |
| All 8 Arc Flash suites, 131 tests | 110 pass, 8 fail, 13 skip |

## Not fixed: stale tests, not caused by ZP-5547

- **AFP_02** expects an SLD on the Arc Flash page. Since V1.36 the SLD has its own page.
- **AFP_04 / AFE_07** look for "Generate Report". The button is now called "Export readiness report".
- **AFE_01** expects a "Library row" column. The grid now shows "Trip configuration".
- **AFE_03**: after choosing ABB, no library match cards appeared within 30 s. This needs a manual check before anyone calls it an app bug.
- **ArcFlashFiltersPagination `testConnectionTypeApplies`** (3 runs): `connectionTypeSelect()` now picks up the new "All buildings" location filter instead of the connection-type filter.

## Gap 1: SLD view bug (ZP-5832)

Two testers on stage, working separately, both found this:
- A switchboard with nothing feeding it from outside shows **RED** in All Nodes, which is correct.
- The same board shows **GREEN** in a view that holds the board without its breakers.

The cause:
1. The view API sends the board's nesting links (breaker → board).
2. The breakers themselves come back only as `reference_nodes`, and the editor never reads those.
3. So the readiness check counts the nesting link as a feed from outside, and the board turns green.

This is the old rule surviving in the view path, not a new regression. The same code is on QA and production. Filed as [ZP-5832](https://egalvanic.atlassian.net/browse/ZP-5832) with a video and 6 stills.
