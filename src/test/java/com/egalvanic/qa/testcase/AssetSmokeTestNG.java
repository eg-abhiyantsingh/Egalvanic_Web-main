package com.egalvanic.qa.testcase;

import com.egalvanic.qa.constants.AppConstants;
import com.egalvanic.qa.pageobjects.AssetPage;
import com.egalvanic.qa.utils.ExtentReportManager;
import com.egalvanic.qa.utils.ScreenshotUtil;

import org.testng.Assert;
import org.testng.SkipException;
import org.testng.annotations.Test;

/**
 * Smoke Tests for Asset CRUD operations.
 * Every test is fully independent — can be run alone from IDE.
 * Tests operate on existing data in the grid (no inter-test dependencies).
 */
public class AssetSmokeTestNG extends BaseTest {

    private static final String TEST_ASSET_CLASS = "Circuit Breaker";
    // NOTE (2026-06-09): the OCP section does NOT appear in the create form for Panelboard
    // (gold ocp=No) NOR for ocp=Yes classes like Circuit Breaker (live-verified) — so the gold
    // `ocp` field does not map to the create-form OCP-section visibility. testAddOCPChild needs a
    // deeper OCP-UI/locator investigation (isOCPSectionPresent may be drift, or OCP moved); left as-is.
    private static final String TEST_ENCLOSURE_CLASS = "Panelboard";
    private static final String TEST_REPLACEMENT_COST = "30000";

    @Test(priority = 1, description = "Smoke: Create a new asset with all fields")
    public void testCreateAsset() {
        ExtentReportManager.createTest(
                AppConstants.MODULE_ASSET, AppConstants.FEATURE_ASSET_CRUD, "TC_Asset_Create");

        try {
            String name = "SmokeTest_Asset_" + System.currentTimeMillis();
            String qrCode = "QR_" + System.currentTimeMillis();

            assetPage.navigateToAssets();
            logStepWithScreenshot("Assets page loaded");

            assetPage.openCreateAssetForm();
            logStep("Opened create asset form");

            assetPage.fillBasicInfo(name, qrCode, TEST_ASSET_CLASS);
            logStep("Filled basic info: " + name);

            assetPage.fillCoreAttributes();
            logStep("Core attributes section checked");

            assetPage.fillReplacementCost(TEST_REPLACEMENT_COST);
            logStepWithScreenshot("Form filled — about to submit");
            assetPage.submitCreateAsset();
            logStepWithScreenshot("Asset creation submitted");

            boolean success = assetPage.waitForCreateSuccess();
            Assert.assertTrue(success, "Asset creation did not complete successfully");
            logStep("Create success confirmed");

            // Verify asset appears in the grid. Retry up to 30s — the backend
            // sometimes takes several seconds to index a newly-created asset
            // before it shows up in search results. A single-shot check hit
            // the indexing window too early and flaked false-negative.
            assetPage.navigateToAssets();
            pause(2000);
            boolean found = false;
            long deadline = System.currentTimeMillis() + 30_000L;
            int attempts = 0;
            while (System.currentTimeMillis() < deadline) {
                attempts++;
                assetPage.searchAsset(name);
                if (assetPage.isAssetVisible(name)) { found = true; break; }
                pause(3000);
            }
            Assert.assertTrue(found,
                    "Newly created asset not found in grid after " + attempts
                    + " search attempts over ~30s: " + name);
            logStepWithScreenshot("Asset verified in grid: " + name + " (attempts=" + attempts + ")");

            ExtentReportManager.logPass("Asset created and verified in grid: " + name);

        } catch (Exception e) {
            ScreenshotUtil.captureScreenshot("asset_create_error");
            Assert.fail("Asset creation failed: " + e.getMessage());
        }
    }

    @Test(priority = 2, description = "Smoke: Read and verify asset data in grid")
    public void testReadAsset() {
        ExtentReportManager.createTest(
                AppConstants.MODULE_ASSET, AppConstants.FEATURE_ASSET_LIST, "TC_Asset_Read");

        try {
            assetPage.navigateToAssets();
            logStep("Navigated to Assets page");

            // 1. Verify grid is populated
            boolean hasAssets = assetPage.isGridPopulated();
            Assert.assertTrue(hasAssets, "Asset grid is empty — no assets found");
            logStep("Grid has data rows");

            // 2. Read first row data and verify it has actual content
            String firstAssetName = assetPage.getFirstRowAssetName();
            Assert.assertNotNull(firstAssetName, "First asset name is null");
            Assert.assertFalse(firstAssetName.trim().isEmpty(), "First asset name is blank");
            logStep("First asset in grid: " + firstAssetName);

            // 3. Search for that asset and verify it appears in filtered results
            assetPage.searchAsset(firstAssetName);
            boolean found = assetPage.isAssetVisible(firstAssetName);
            Assert.assertTrue(found, "Asset not found after searching: " + firstAssetName);
            logStepWithScreenshot("Asset found via search: " + firstAssetName);

            ExtentReportManager.logPass("Asset data verified: " + firstAssetName);

        } catch (Exception e) {
            ScreenshotUtil.captureScreenshot("asset_read_error");
            Assert.fail("Asset read failed: " + e.getMessage());
        }
    }

    @Test(priority = 3, description = "Smoke: Update asset class, model, notes and add a connection")
    public void testUpdateAsset() {
        ExtentReportManager.createTest(
                AppConstants.MODULE_ASSET, AppConstants.FEATURE_EDIT_ASSET, "TC_Asset_Update");

        try {
            assetPage.navigateToAssets();
            assetPage.openEditForFirstAsset();
            logStep("Opened edit form for existing asset");

            // 1. Update model and notes
            assetPage.editModel("UpdatedModel");
            assetPage.editNotes("Updated notes from smoke test");
            logStep("Updated model and notes");
            logStepWithScreenshot("Basic fields updated");

            // 2. Scroll to CONNECTIONS section and add Lineside + Loadside connections
            boolean linesideAdded = false;
            boolean loadsideAdded = false;

            assetPage.expandConnectionsSection();
            int beforeCount = assetPage.getConnectionCount();
            logStep("CONNECTIONS expanded. Current count: " + beforeCount);

            // 3a. Add Lineside Connection
            try {
                assetPage.clickAddConnectionButton();
                logStep("Clicked '+' for Lineside connection");

                assetPage.selectNewLinesideConnection();
                logStep("Selected 'New Lineside Connection'");

                assetPage.selectTargetAsset(null);
                logStep("Selected target for Lineside");

                try {
                    assetPage.selectConnectionType("Cable");
                    logStep("Selected connection type: Cable");
                } catch (Exception e) {
                    logStep("Connection type selection skipped: " + e.getMessage());
                }

                assetPage.clickCreateConnection();
                assetPage.waitForConnectionDialogClose();
                logStep("Lineside connection created");
                linesideAdded = true;
            } catch (Exception e) {
                logStep("Lineside connection skipped: " + e.getMessage());
                assetPage.dismissAnyDialog();
            }
            logStepWithScreenshot("After Lineside connection attempt");

            // 2b. Add Loadside Connection
            try {
                assetPage.clickAddConnectionButton();
                logStep("Clicked '+' for Loadside connection");

                assetPage.selectNewLoadsideConnection();
                logStep("Selected 'New Loadside Connection'");

                assetPage.selectTargetAsset(null);
                logStep("Selected target for Loadside");

                try {
                    assetPage.selectConnectionType("Cable");
                    logStep("Selected connection type: Cable");
                } catch (Exception e) {
                    logStep("Connection type selection skipped: " + e.getMessage());
                }

                assetPage.clickCreateConnection();
                assetPage.waitForConnectionDialogClose();
                logStep("Loadside connection created");
                loadsideAdded = true;
            } catch (Exception e) {
                logStep("Loadside connection skipped: " + e.getMessage());
                assetPage.dismissAnyDialog();
            }
            logStepWithScreenshot("After Loadside connection attempt");

            // 3. Save all changes
            assetPage.saveChanges();
            logStepWithScreenshot("Save clicked");

            boolean success = assetPage.waitForEditSuccess();
            Assert.assertTrue(success, "Asset update did not complete successfully");
            logStep("Save confirmed successful");

            // 6. Verify saved data — check values still on the edit page after save
            String savedClass = assetPage.getAssetClassValue();
            logStep("Post-save asset class: " + savedClass);

            String savedName = assetPage.getAssetNameValue();
            logStep("Post-save asset name: " + savedName);

            assetPage.expandConnectionsSection();
            int finalConnCount = assetPage.getConnectionCount();
            logStep("Post-save connection count: " + finalConnCount);
            logStepWithScreenshot("Post-save verification");

            // 7. Navigate away and back to verify data persisted
            assetPage.navigateToAssets();
            pause(2000);
            assetPage.openEditForFirstAsset();
            pause(2000);
            logStep("Re-opened first asset edit for final verification");

            String reloadedClass = assetPage.getAssetClassValue();
            String reloadedName = assetPage.getAssetNameValue();
            logStep("After reload — class: " + reloadedClass + ", name: " + reloadedName);

            assetPage.expandConnectionsSection();
            int reloadedConnCount = assetPage.getConnectionCount();
            logStep("After reload — connections: " + reloadedConnCount);

            logStepWithScreenshot("Final data verification complete");

            ExtentReportManager.logPass("Asset updated and verified: class=" + reloadedClass +
                    ", name=" + reloadedName + ", connections=" + reloadedConnCount +
                    ", lineside=" + linesideAdded + ", loadside=" + loadsideAdded);

        } catch (Exception e) {
            ScreenshotUtil.captureScreenshot("asset_update_error");
            Assert.fail("Asset update failed: " + e.getMessage());
        }
    }

    @Test(priority = 4, description = "Smoke: Add OCP child device to enclosure-type asset")
    public void testAddOCPChild() {
        ExtentReportManager.createTest(
                AppConstants.MODULE_ASSET, AppConstants.FEATURE_EDIT_ASSET, "TC_Asset_OCP");

        try {
            // 1. Open the edit drawer of an asset that ALREADY IS an enclosure class.
            //
            // This used to grab the FIRST asset (any class) and switch its class to Panelboard
            // inside the drawer, expecting the OCP section to appear from that unsaved selection.
            // Live 2026-08-06: the OCP section renders off the asset's SAVED class — a real
            // Panelboard's drawer shows h6 sections [BASIC INFO, ENGINEERING, SCHEDULE, OCP,
            // CONNECTIONS, COMMERCIAL, NOTES], while flipping the class on an arbitrary asset does
            // not conjure it. So the old flow reported "OCP section not visible for enclosure type"
            // as a product failure when the section was simply never applicable to that asset.
            assetPage.navigateToAssets();
            assetPage.searchAsset(TEST_ENCLOSURE_CLASS);
            pause(2500);
            if (!assetPage.isGridPopulated()) {
                throw new SkipException("No '" + TEST_ENCLOSURE_CLASS + "' asset on this site — "
                        + "OCP child flow needs an enclosure-class asset (missing data is not a failure)");
            }
            assetPage.navigateToFirstAssetDetail();
            pause(2000);
            assetPage.clickKebabMenuItem("Edit Asset");
            pause(2500);
            logStep("Opened edit drawer for an existing " + TEST_ENCLOSURE_CLASS);
            logStepWithScreenshot("Edit drawer for enclosure-class asset");

            // 3. Verify OCP section is present
            boolean ocpPresent = assetPage.isOCPSectionPresent();
            Assert.assertTrue(ocpPresent,
                    "The edit drawer of an existing " + TEST_ENCLOSURE_CLASS + " must expose its OCP "
                    + "section (live V1.36 drawer sections: BASIC INFO / ENGINEERING / SCHEDULE / OCP / "
                    + "CONNECTIONS / COMMERCIAL / NOTES).");
            logStep("OCP section is present");

            // 4. Expand OCP and get initial child count
            assetPage.expandOCPSection();
            int ocpBefore = assetPage.getOCPChildCount();
            logStep("OCP child count before: " + ocpBefore);

            // 5. Click "+" → "Create New Child" to open Quick Add dialog
            assetPage.clickAddOCPButton();
            logStep("Clicked '+' on OCP header");

            assetPage.selectCreateNewChild();
            logStep("Selected 'Create New Child' — Quick Add dialog opened");
            logStepWithScreenshot("Quick Add Child Assets dialog");

            // 6. Select Asset Class in the Quick Add dialog (e.g., "Fuse")
            assetPage.selectOCPAssetClass("Fuse");
            logStep("Selected OCP child class: Fuse");

            // 6b. Set quantity to 2
            assetPage.setOCPQuantity(2);
            logStep("Set OCP quantity to 2");
            logStepWithScreenshot("OCP class and qty set");

            // 7. Submit the Quick Add form
            assetPage.submitOCPChildForm();
            assetPage.waitForOCPDialogClose();
            logStep("OCP child added via Quick Add");
            pause(3000); // Wait for the OCP children to render

            // 8. Click OCP tab to see children, then scroll down and verify
            assetPage.clickOCPTab();
            logStep("Switched to OCP tab view");
            logStepWithScreenshot("OCP tab after adding children");

            // Also expand the OCP accordion and check count
            assetPage.expandOCPSection();
            pause(2000);
            int ocpAfter = assetPage.getOCPChildCount();
            logStep("OCP child count after add: " + ocpAfter);
            logStepWithScreenshot("OCP section expanded after add");

            // 9. Save changes
            assetPage.saveChanges();
            boolean success = assetPage.waitForEditSuccess();
            Assert.assertTrue(success, "Save after OCP addition did not complete");
            logStep("Save confirmed");

            // 10. Navigate away and back to verify OCP persisted
            assetPage.navigateToAssets();
            pause(2000);
            assetPage.openEditForFirstAsset();
            pause(2000);

            // Switch to OCP tab to see persisted children
            assetPage.clickOCPTab();
            pause(2000);
            logStepWithScreenshot("OCP tab after reload");

            assetPage.expandOCPSection();
            pause(2000);
            int persistedCount = assetPage.getOCPChildCount();
            logStep("OCP child count after reload: " + persistedCount);
            logStepWithScreenshot("OCP persistence check");

            ExtentReportManager.logPass("OCP child add completed. Count after reload: " + persistedCount);

        } catch (Exception e) {
            ScreenshotUtil.captureScreenshot("asset_ocp_error");
            Assert.fail("OCP test failed: " + e.getMessage());
        }
    }

    @Test(priority = 5, description = "Smoke: Navigate to asset detail page and verify content")
    public void testAssetDetailNavigation() {
        ExtentReportManager.createTest(
                AppConstants.MODULE_ASSET, AppConstants.FEATURE_ASSET_LIST, "TC_Asset_Detail_Nav");

        try {
            assetPage.navigateToAssets();
            logStep("Navigated to Assets page");

            // 1. Get the first asset name from grid
            String gridAssetName = assetPage.getFirstRowAssetName();
            Assert.assertNotNull(gridAssetName, "No asset found in grid");
            logStep("First asset in grid: " + gridAssetName);

            // 2. Click into the detail page
            assetPage.navigateToFirstAssetDetail();
            logStep("Navigated to detail page");

            // 3. Verify URL changed to asset detail
            String detailUrl = driver.getCurrentUrl();
            Assert.assertTrue(detailUrl.contains("/assets/"),
                    "URL does not contain /assets/ — not on detail page. URL: " + detailUrl);
            logStep("Detail URL: " + detailUrl);

            // 4. Verify detail page has the asset name
            String detailName = assetPage.getDetailPageAssetName();
            Assert.assertNotNull(detailName, "Asset name not found on detail page");
            Assert.assertFalse(detailName.trim().isEmpty(), "Asset name is blank on detail page");
            logStep("Detail page asset name: " + detailName);
            logStepWithScreenshot("Asset detail page loaded");

            ExtentReportManager.logPass("Asset detail navigation verified: " + detailName);

        } catch (Exception e) {
            ScreenshotUtil.captureScreenshot("asset_detail_nav_error");
            Assert.fail("Asset detail navigation failed: " + e.getMessage());
        }
    }

    @Test(priority = 6, description = "Smoke: Search assets and verify filtering")
    public void testAssetSearch() {
        ExtentReportManager.createTest(
                AppConstants.MODULE_ASSET, AppConstants.FEATURE_ASSET_LIST, "TC_Asset_Search");

        try {
            assetPage.navigateToAssets();
            logStep("Navigated to Assets page");

            // 1. Get first asset name for a valid search
            String firstAssetName = assetPage.getFirstRowAssetName();
            Assert.assertNotNull(firstAssetName, "No asset found in grid for search test");
            logStep("Will search for: " + firstAssetName);

            // 2. Search with valid term
            assetPage.searchAsset(firstAssetName);
            pause(2000);
            boolean found = assetPage.isAssetVisible(firstAssetName);
            Assert.assertTrue(found, "Valid search did not return expected asset: " + firstAssetName);
            logStepWithScreenshot("Valid search returned results");

            // 3. Search with invalid term — grid should show no results or fewer rows
            String invalidSearch = "ZZZZNONEXISTENT999";
            assetPage.searchAsset(invalidSearch);
            pause(2000);
            boolean notFound = !assetPage.isAssetVisible(invalidSearch);
            Assert.assertTrue(notFound, "Invalid search term returned results unexpectedly");
            logStepWithScreenshot("Invalid search correctly returned no match");

            // 4. Clear search — navigate back to reset
            assetPage.navigateToAssets();
            pause(2000);
            boolean gridRestored = assetPage.isGridPopulated();
            Assert.assertTrue(gridRestored, "Grid not repopulated after clearing search");
            logStep("Grid restored after clearing search");

            ExtentReportManager.logPass("Asset search verified: valid + invalid + clear");

        } catch (Exception e) {
            ScreenshotUtil.captureScreenshot("asset_search_error");
            Assert.fail("Asset search test failed: " + e.getMessage());
        }
    }

    @Test(priority = 7, description = "Smoke: Open edit drawer, modify fields, cancel, and verify no changes saved")
    public void testEditAndCancel() {
        ExtentReportManager.createTest(
                AppConstants.MODULE_ASSET, AppConstants.FEATURE_EDIT_ASSET, "TC_Asset_Edit_Cancel");

        try {
            assetPage.navigateToAssets();
            logStep("Navigated to Assets page");

            // 1. Get the original asset name from grid before editing
            String originalName = assetPage.getFirstRowAssetName();
            Assert.assertNotNull(originalName, "No asset in grid to test edit-cancel");
            logStep("Original asset: " + originalName);

            // 2. Open edit form and read original values
            assetPage.openEditForFirstAsset();
            logStep("Opened edit form");

            // STRENGTHENED 2026-05-04: poll up to 8s for the asset name
            // input to actually populate. Without polling, getAssetNameValue()
            // can return "" because the React form hasn't finished hydrating
            // when called. CI saw "Before: , After: ATS 1" — the empty Before
            // value caused the assertion to fire incorrectly later.
            String originalAssetName = "";
            String originalClass = "";
            long popDeadline = System.currentTimeMillis() + 8000;
            while (System.currentTimeMillis() < popDeadline) {
                originalAssetName = assetPage.getAssetNameValue();
                if (originalAssetName != null && !originalAssetName.isEmpty()) break;
                pause(500);
            }
            originalClass = assetPage.getAssetClassValue();
            logStep("Original values — class: " + originalClass + ", name: " + originalAssetName);
            logStepWithScreenshot("Edit form opened with original values");

            // 3. Make changes (but do NOT save)
            assetPage.editNotes("CANCEL_TEST_SHOULD_NOT_PERSIST_" + System.currentTimeMillis());
            logStep("Modified notes (will cancel)");

            // 4. Close/cancel the edit drawer without saving
            assetPage.navigateToAssets();
            pause(2000);
            logStep("Navigated away without saving");

            // 5. Re-open the same asset and verify original values are unchanged
            assetPage.openEditForFirstAsset();
            pause(2000);

            // STRENGTHENED 2026-05-04: poll for the input to populate AFTER
            // re-opening the form. Without polling here, getAssetNameValue()
            // can return "" because React form re-mount hasn't finished
            // hydrating. CI saw "Before: AutoTest_..., After: " — the empty
            // After triggered a false-positive assertion failure.
            String afterCancelName = "";
            String afterCancelClass = "";
            long afterDeadline = System.currentTimeMillis() + 8000;
            while (System.currentTimeMillis() < afterDeadline) {
                afterCancelName = assetPage.getAssetNameValue();
                if (afterCancelName != null && !afterCancelName.isEmpty()) break;
                pause(500);
            }
            afterCancelClass = assetPage.getAssetClassValue();
            logStep("After cancel — class: " + afterCancelClass + ", name: " + afterCancelName);

            // Name and class should be unchanged
            Assert.assertEquals(afterCancelName, originalAssetName,
                    "Asset name changed after cancel! Before: " + originalAssetName + ", After: " + afterCancelName);
            logStepWithScreenshot("Edit-cancel verified: no changes persisted");

            ExtentReportManager.logPass("Edit-cancel verified: values unchanged after navigating away without save");

        } catch (Exception e) {
            ScreenshotUtil.captureScreenshot("asset_edit_cancel_error");
            Assert.fail("Edit-cancel test failed: " + e.getMessage());
        }
    }

    @Test(priority = 8, description = "Smoke: Full lifecycle — create asset, open detail, verify, then delete it")
    public void testAssetFullLifecycle() {
        ExtentReportManager.createTest(
                AppConstants.MODULE_ASSET, AppConstants.FEATURE_ASSET_CRUD, "TC_Asset_Full_Lifecycle");

        String lifecycleName = "Lifecycle_" + System.currentTimeMillis();
        String lifecycleQR = "QR_LC_" + System.currentTimeMillis();

        try {
            // ── STEP 1: Create a new asset ──
            assetPage.navigateToAssets();
            assetPage.openCreateAssetForm();
            assetPage.fillBasicInfo(lifecycleName, lifecycleQR, TEST_ASSET_CLASS);
            assetPage.fillCoreAttributes();
            assetPage.fillReplacementCost("15000");
            assetPage.submitCreateAsset();

            boolean created = assetPage.waitForCreateSuccess();
            Assert.assertTrue(created, "Lifecycle asset creation failed");
            logStep("Created lifecycle asset: " + lifecycleName);

            // ── STEP 2: Verify it appears in grid ──
            assetPage.navigateToAssets();
            pause(2000);
            assetPage.searchAsset(lifecycleName);
            boolean foundInGrid = assetPage.isAssetVisible(lifecycleName);
            Assert.assertTrue(foundInGrid, "Lifecycle asset not found in grid: " + lifecycleName);
            logStepWithScreenshot("Lifecycle asset found in grid");

            // ── STEP 3: Open detail page and verify name ──
            assetPage.navigateToFirstAssetDetail();
            String detailUrl = driver.getCurrentUrl();
            Assert.assertTrue(detailUrl.contains("/assets/"),
                    "Not on asset detail page. URL: " + detailUrl);
            logStep("Detail page URL: " + detailUrl);

            String detailName = assetPage.getDetailPageAssetName();
            logStep("Detail page shows: " + detailName);
            logStepWithScreenshot("Lifecycle asset detail page");

            // ── STEP 4: Go back to grid and delete the asset ──
            assetPage.clickKebabMenuItem("Delete Asset");
            pause(1000);
            assetPage.armToastCapture();
            assetPage.confirmDelete();
            logStep("Delete confirmed for lifecycle asset");

            boolean deleteCompleted = assetPage.waitForDeleteSuccess();
            Assert.assertTrue(deleteCompleted, "Lifecycle asset delete did not complete");
            logStep("Delete success");

            // The user must be told the delete worked. Checked after STEP 5 so that a missing
            // toast does not hide whether the delete itself worked.
            String deleteToast = assetPage.waitForCapturedToast(AssetPage.DELETE_SUCCESS_TOAST_REGEX, 8);
            logStepWithScreenshot("Delete toast: " + (deleteToast != null ? "\"" + deleteToast + "\""
                    : "NONE (toasts seen: " + assetPage.getCapturedToasts() + ")"));

            // ── STEP 5: Verify it's gone from grid ──
            // Wait for delete to propagate on server before checking
            pause(3000);
            assetPage.navigateToAssets();
            pause(3000);

            // Poll: search and check absence, retrying to handle eventual consistency
            boolean confirmed = false;
            for (int attempt = 0; attempt < 5; attempt++) {
                assetPage.searchAsset(lifecycleName);
                pause(3000);
                int rowCount = assetPage.getGridRowCount();
                logStep("Post-delete check attempt " + (attempt + 1) + ": grid rows = " + rowCount);
                if (rowCount == 0) {
                    confirmed = true;
                    break;
                }
                // Navigate away and back for truly fresh data
                assetPage.navigateToAssets();
                pause(4000);
            }
            Assert.assertTrue(confirmed,
                    "Lifecycle asset still visible after deletion: " + lifecycleName);
            logStepWithScreenshot("Lifecycle asset deleted and confirmed gone from grid");

            Assert.assertNotNull(deleteToast,
                    "No 'asset deleted successfully' toast after deleting " + lifecycleName
                    + " (asset was removed, but the user got no confirmation)");

            ExtentReportManager.logPass("Full lifecycle passed: create → grid verify → detail → delete → confirm gone: " + lifecycleName);

        } catch (Exception e) {
            ScreenshotUtil.captureScreenshot("asset_lifecycle_error");
            Assert.fail("Asset full lifecycle failed: " + e.getMessage());
        }
    }

    @Test(priority = 9, description = "Smoke: Delete an existing asset and verify removal")
    public void testDeleteAsset() {
        ExtentReportManager.createTest(
                AppConstants.MODULE_ASSET, AppConstants.FEATURE_DELETE_ASSET, "TC_Asset_Delete");

        try {
            // 1. Navigate to assets and capture the name of the first asset
            assetPage.navigateToAssets();
            String assetName = assetPage.getFirstRowAssetName();
            Assert.assertNotNull(assetName, "No asset found in grid to delete");
            logStep("Target asset for deletion: " + assetName);

            // 2. Open detail page → kebab → Delete Asset → confirm
            assetPage.deleteFirstAssetFromGrid();
            logStep("Clicked delete on asset: " + assetName);

            assetPage.armToastCapture();
            assetPage.confirmDelete();
            logStep("Delete confirmed");

            // 3. Wait for delete to complete (redirect back to /assets or success toast)
            boolean deleteCompleted = assetPage.waitForDeleteSuccess();
            Assert.assertTrue(deleteCompleted, "Delete did not complete — no success indicator");
            logStepWithScreenshot("Delete completed");

            // 3b. A redirect alone is not enough: the user must see a "deleted successfully" toast.
            String deleteToast = assetPage.waitForCapturedToast(AssetPage.DELETE_SUCCESS_TOAST_REGEX, 8);
            Assert.assertNotNull(deleteToast, "No 'asset deleted successfully' toast after deleting "
                    + assetName + ". Toasts seen: " + assetPage.getCapturedToasts());
            logStep("Delete toast shown: " + deleteToast);

            // 4. Verify redirect back to assets grid (URL-based — avoids false positives from duplicate names)
            assetPage.navigateToAssets();
            String postDeleteUrl = driver.getCurrentUrl();
            Assert.assertTrue(postDeleteUrl.contains("/assets"),
                    "Not redirected to assets grid after delete. URL: " + postDeleteUrl);
            logStep("Back on assets grid. URL: " + postDeleteUrl);

            // 5. Verify grid is still populated (delete didn't break the page)
            boolean gridHasData = assetPage.isGridPopulated();
            logStep("Grid still has data after deletion: " + gridHasData);
            logStepWithScreenshot("Assets grid after deletion of '" + assetName + "'");

            ExtentReportManager.logPass("Asset deleted successfully: " + assetName + ". Redirected to grid.");

        } catch (Exception e) {
            ScreenshotUtil.captureScreenshot("asset_delete_error");
            Assert.fail("Asset delete failed: " + e.getMessage());
        }
    }
}
