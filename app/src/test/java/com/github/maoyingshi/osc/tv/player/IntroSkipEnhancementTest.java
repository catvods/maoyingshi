package com.github.maoyingshi.osc.tv.player;

import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.*;

public class IntroSkipEnhancementTest {
    @Test public void displayOnlyLookupDoesNotEnableAutomaticSkippingInAnyPlayer() throws Exception {
        Path root = Files.isDirectory(Path.of("src")) ? Path.of("src") : Path.of("app/src");
        for (String flavor : new String[]{"main", "mobile", "leanback"}) {
            String page = flavor.equals("main") ? "TmdbDetailActivity" : "VideoActivity";
            Path path = root.resolve(flavor + "/java/com/github/maoyingshi/osc/tv/ui/activity/" + page + ".java");
            String source = Files.readString(path);
            int request = source.indexOf("private void requestIntroSkipPlan()");
            int callback = source.indexOf("private void onIntroSkipPlanLoaded()", request);
            assertTrue(flavor, source.substring(request, callback).contains("Setting.shouldLoadIntroSkipPlan()"));
            int apply = source.indexOf("private boolean applyAutoIntroSkip()");
            assertTrue(flavor, source.substring(apply, source.indexOf("\n    }", apply)).contains("!Setting.isIntroSkipEnabled()"));
            assertTrue(flavor, source.contains(".setIntroSkipTimeline("));
            assertTrue(flavor, source.contains(".setUndoListener("));
        }
    }

    @Test public void returningFromSettingsRefreshesHighlightsInEveryPlayer() throws Exception {
        Path root = Files.isDirectory(Path.of("src")) ? Path.of("src") : Path.of("app/src");
        for (String flavor : new String[]{"main", "mobile", "leanback"}) {
            String page = flavor.equals("main") ? "TmdbDetailActivity" : "VideoActivity";
            Path path = root.resolve(flavor + "/java/com/github/maoyingshi/osc/tv/ui/activity/" + page + ".java");
            String source = Files.readString(path);
            int resume = source.indexOf("protected void onResume()");
            assertTrue(flavor, resume >= 0);
            String body = source.substring(resume, source.indexOf("\n    }", resume));
            // Not gated on a source-rules change: a highlights/colour toggle in
            // settings must repaint (and load a plan if newly enabled) on return.
            assertTrue(flavor, body.contains("Setting.shouldLoadIntroSkipPlan() && player() != null"));
            assertTrue(flavor, body.contains("requestIntroSkipPlan()"));
            assertFalse(flavor, body.contains("refreshSourceRules()) {"));
        }
        String seek = Files.readString(root.resolve(
                "main/java/com/github/maoyingshi/osc/tv/ui/custom/CustomSeekView.java"));
        assertTrue(seek.contains("refreshIntroSkipTimelineIfChanged()"));
    }
}
