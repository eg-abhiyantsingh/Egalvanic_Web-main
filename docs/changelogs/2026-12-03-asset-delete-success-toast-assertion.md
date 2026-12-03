# Asset delete must show a "deleted successfully" toast: automation now fails without it

**Date:** 3 Dec 2026 (IST)
**Prompt:** "when you delete asset there should be toast message asset is deleted successfully"

## What we found on QA (acme.qa.egalvanic.ai, site "Test site", web)
- **Create** asset shows a success toast: "QA_DeleteToast_03Dec asset a été créé avec succès".
- **Delete** asset (asset page, ⋮ menu, Delete Asset, confirm "Supprimer") removes the asset and
  returns to the Assets list, but shows **no toast at all**. The user gets no confirmation.
- Recorded as `asset_delete_no_success_toast_web_qa.gif` (browser downloads folder).

## Why the automation never caught it
`AssetPage.waitForDeleteSuccess()` passes on **any** of these:
- a redirect to `/assets`;
- a toast;
- the list grid being visible.

The app always redirects, so the test passed even with no toast. The method also never looked at
sonner toasts (`[data-sonner-toast]`), which the app uses in other places.

## Code changes

### `src/main/java/com/egalvanic/qa/pageobjects/AssetPage.java`
Added a toast recorder (new "TOAST CAPTURE" section):
- `armToastCapture()` installs a `MutationObserver` on `document.body`. It records the text of every
  toast that appears: sonner, MUI Snackbar/Alert, `role=alert|status`, Toastify.
  - **Why an observer and not a poll:** toasts can disappear in about 2 s. The delete also triggers a
    route change and a grid reload, and a slow poll can miss the toast completely. The observer runs
    inside the page, so it sees every toast as it is drawn.
  - Toasts already on screen when it is armed are ignored, for example a lingering "created" toast
    from the create step. This prevents a false pass.
  - It lives on `window`, so it survives SPA route changes (detail page to `/assets`).
- `getCapturedToasts()` returns every recorded toast, for logging and failure messages.
- `waitForCapturedToast(regex, timeoutSec)` waits for a recorded toast that matches the regex and
  doesn't read as an error (error, fail, échec, erreur).
- `DELETE_SUCCESS_TOAST_REGEX = "delet|remov|supprim"` requires the toast to say *deleted*, in the
  English or French UI. A generic "success" toast is not enough.

### `src/test/java/com/egalvanic/qa/testcase/AssetSmokeTestNG.java`
- `testAssetFullLifecycle`: arms the recorder just before `confirmDelete()`, then asserts the delete
  toast. The assertion runs **after** the "asset gone from grid" check, so one run reports both whether
  the delete worked and whether the user was told.
- `testDeleteAsset`: same arming. Asserts the toast right after the delete completes.
- Added the missing `import com.egalvanic.qa.pageobjects.AssetPage;`.

## Validation
1. `mvn -q test-compile` exits 0.
2. **Positive control** (live browser, same JavaScript as `armToastCapture`): armed before a
   **create**, it recorded `"QA_DeleteToast_Ctrl_03Dec asset a été créé avec succès"`, so the recorder
   does catch toasts.
3. **Negative** (same recorder, re-armed): delete of that asset recorded `[]`. The observer was still
   running after the route change to `/assets`.
4. **Real test run:** `testAssetFullLifecycle` alone (suite XML with one method). It **fails for the
   right reason**. The asset is created, found and deleted, and is confirmed gone from the grid, then:
   `AssertionError: No 'asset deleted successfully' toast after deleting Lifecycle_1796284635630
   (asset was removed, but the user got no confirmation)`

The test stays red until the app shows a delete toast. That is intended, because it now guards this
behaviour.

## Not done yet
- iOS and Android asset delete not checked yet (parity).
- Other delete entry points (bulk delete from the grid) not checked yet.
- Side observation, not proven: after the second delete on Test site, the Arc Flash readiness card
  went from "62 of 278 fields" (22%) to "62 of 375 fields" (17%), with the same 79 assets. Other users
  share the site, so this needs a controlled repro before it can be called a bug.
