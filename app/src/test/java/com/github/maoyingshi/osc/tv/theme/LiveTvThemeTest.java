package com.github.maoyingshi.osc.tv.theme;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Wiring contract for the live page theme coverage (mobile portrait embedded mode).
 *
 * <p>The live list used to be a fixed dark wallpaper page in both modes: black overlay
 * rows ({@code shape_live}), a black gradient list container
 * ({@code shape_live_embedded_list}), white card text, and a fixed indigo glass settings
 * panel ({@code shape_dialog_control_glass_panel}). The overlay (landscape) menu keeps
 * that dark-on-video look on purpose; the embedded list and the settings panel must
 * follow the theme tokens instead.
 *
 * <p>Token mapping is asserted on the frozen {@link ThemeTokens#light()} /
 * {@link ThemeTokens#dark()} fixtures (pure Java, no Android runtime), plus a WCAG
 * contrast check on every text/fill pair in both modes. The activity/adapter/dialog
 * wiring is asserted on source, like {@link LiveListScrimWiringTest}: the live page
 * needs an Android runtime for its real behaviour.
 */
public class LiveTvThemeTest {

    // ------------------------------------------------------------------ token 映射

    @Test
    public void listBackgroundIsThePageSurfaceInBothModes() {
        assertEquals(ThemeTokens.light().colorSurface(), LiveTvTheme.listBackground(ThemeTokens.light()));
        assertEquals(ThemeTokens.dark().colorSurface(), LiveTvTheme.listBackground(ThemeTokens.dark()));
    }

    @Test
    public void cardFillIsOneContainerStepAboveTheListInBothModes() {
        assertEquals(ThemeTokens.light().colorSurfaceContainerHigh(), LiveTvTheme.cardFill(ThemeTokens.light()));
        assertEquals(ThemeTokens.dark().colorSurfaceContainerHigh(), LiveTvTheme.cardFill(ThemeTokens.dark()));
    }

    @Test
    public void rowFillKeepsClassicOneStepMoreSolidThanTransparent() {
        ThemeTokens light = ThemeTokens.light();
        assertEquals(light.colorSurfaceContainer(), LiveTvTheme.rowFill(light, false));
        assertEquals(light.colorSurfaceContainerHigh(), LiveTvTheme.rowFill(light, true));
        ThemeTokens dark = ThemeTokens.dark();
        assertEquals(dark.colorSurfaceContainer(), LiveTvTheme.rowFill(dark, false));
        assertEquals(dark.colorSurfaceContainerHigh(), LiveTvTheme.rowFill(dark, true));
    }

    @Test
    public void selectedRowAndSelectedPillShareOneSelectedColour() {
        for (ThemeTokens tokens : new ThemeTokens[]{ThemeTokens.light(), ThemeTokens.dark()}) {
            assertEquals(tokens.colorSecondaryContainer(), LiveTvTheme.rowFillSelected(tokens));
            assertEquals(tokens.colorSecondaryContainer(), LiveTvTheme.pillFillSelected(tokens));
            assertEquals(tokens.colorOnSecondaryContainer(), LiveTvTheme.rowTextSelected(tokens));
            assertEquals(tokens.colorOnSecondaryContainer(), LiveTvTheme.pillTextSelected(tokens));
        }
    }

    @Test
    public void panelGradientRunsHighContainerToContainer() {
        for (ThemeTokens tokens : new ThemeTokens[]{ThemeTokens.light(), ThemeTokens.dark()}) {
            assertEquals(tokens.colorSurfaceContainerHigh(), LiveTvTheme.panelTop(tokens));
            assertEquals(tokens.colorSurfaceContainer(), LiveTvTheme.panelBottom(tokens));
        }
    }

    // ------------------------------------------------------------------ 对比度（正文 4.5:1）

    @Test
    public void everyLiveTextOnFillPairMeetsTextContrastInBothModes() {
        for (ThemeTokens tokens : new ThemeTokens[]{ThemeTokens.light(), ThemeTokens.dark()}) {
            assertContrastAtLeast("row text / row fill",
                    LiveTvTheme.rowText(tokens), LiveTvTheme.rowFill(tokens, false), 4.5);
            assertContrastAtLeast("row text / classic row fill",
                    LiveTvTheme.rowText(tokens), LiveTvTheme.rowFill(tokens, true), 4.5);
            assertContrastAtLeast("selected row text / selected row fill",
                    LiveTvTheme.rowTextSelected(tokens), LiveTvTheme.rowFillSelected(tokens), 4.5);
            assertContrastAtLeast("card title / card fill",
                    tokens.colorOnSurface(), LiveTvTheme.cardFill(tokens), 4.5);
            assertContrastAtLeast("pill text / pill fill",
                    LiveTvTheme.pillText(tokens), LiveTvTheme.pillFill(tokens), 4.5);
            assertContrastAtLeast("selected pill text / selected pill fill",
                    LiveTvTheme.pillTextSelected(tokens), LiveTvTheme.pillFillSelected(tokens), 4.5);
            assertContrastAtLeast("panel title / panel top",
                    LiveTvTheme.titleText(tokens), LiveTvTheme.panelTop(tokens), 4.5);
            assertContrastAtLeast("panel title / panel bottom",
                    LiveTvTheme.titleText(tokens), LiveTvTheme.panelBottom(tokens), 4.5);
        }
    }

    // ------------------------------------------------------------------ 接线（源码断言）

    @Test
    public void theMobileLiveActivityThemesTheEmbeddedListAndLeavesTheOverlayAlone() throws Exception {
        String activity = read("src/mobile/java/com/github/maoyingshi/osc/tv/ui/activity/LiveActivity.java");
        assertTrue(activity.contains("import com.github.maoyingshi.osc.tv.theme.LiveTvTheme;"));
        String style = bodyOf(activity, "private void applyLiveListStyle()");
        assertTrue("embedded list must come from the theme tokens",
                style.contains("LiveTvTheme.listBackgroundDrawable(tokens)"));
        assertTrue("TV card must come from the theme tokens",
                style.contains("LiveTvTheme.cardBackground(tokens, density)"));
        assertTrue("card icons must be tinted to the theme text colour",
                style.contains("tokens.colorOnSurface()"));
        assertTrue("overlay menu must keep the black video scrim",
                style.contains("LiveListScrim.create(this)"));
        assertTrue("adapters must learn the overlay/embedded switch",
                style.contains("setMenuOverlay(liveMenuOverlay)"));
    }

    @Test
    public void theLiveAdaptersThemeRowsOnlyWhenEmbedded() throws Exception {
        for (String adapter : new String[]{"ChannelAdapter", "GroupAdapter", "EpgDataAdapter"}) {
            String source = read("src/mobile/java/com/github/maoyingshi/osc/tv/ui/adapter/" + adapter + ".java");
            assertTrue(adapter + " must expose the overlay switch",
                    source.contains("public void setMenuOverlay(boolean overlay)"));
            assertTrue(adapter + " must keep the dark row over video",
                    source.contains("if (menuOverlay)"));
            assertTrue(adapter + " must theme the embedded row",
                    source.contains("LiveTvTheme.rowBackground("));
            assertTrue(adapter + " must theme the embedded row text",
                    source.contains("LiveTvTheme.rowTextColors(tokens)"));
        }
    }

    @Test
    public void theLiveControlDialogThemesItsOwnPanelOnly() throws Exception {
        String dialog = read("src/mobile/java/com/github/maoyingshi/osc/tv/ui/dialog/LiveControlDialog.java");
        assertTrue(dialog.contains("private void applyPanelTheme()"));
        assertTrue(dialog.contains("LiveTvTheme.panelBackground(tokens, density)"));
        assertTrue(dialog.contains("LiveTvTheme.pillBackground(requireContext(), tokens)"));
        assertTrue(dialog.contains("LiveTvTheme.pillTextColors(tokens)"));
        String layout = read("src/mobile/res/layout/dialog_live_control.xml");
        assertTrue("section titles need ids so the dialog can recolour them",
                layout.contains("android:id=\"@+id/titlePlay\"")
                        && layout.contains("android:id=\"@+id/titleAction\"")
                        && layout.contains("android:id=\"@+id/titlePreference\"")
                        && layout.contains("android:id=\"@+id/titleDisplayStyle\"")
                        && layout.contains("android:id=\"@+id/titleOsd\"")
                        && layout.contains("android:id=\"@+id/titleScale\"")
                        && layout.contains("android:id=\"@+id/titlePlayer\""));
    }

    @Test
    public void theTvCardTextFollowsTheThemeRoles() throws Exception {
        String layout = read("src/mobile/res/layout/activity_live.xml");
        assertTrue(layout.contains("android:id=\"@+id/liveTitle\""));
        assertTrue(layout.contains("android:textColor=\"?attr/colorOnSurface\""));
        assertTrue(layout.contains("android:textColor=\"?attr/colorOnSurfaceVariant\""));
        assertTrue("no hardcoded white card text may remain",
                !layout.contains("android:textColor=\"@color/white\"")
                        && !layout.contains("android:textColor=\"@color/white_80\"")
                        && !layout.contains("android:textColor=\"@color/white_70\"")
                        && !layout.contains("android:textColor=\"@color/white_90\""));
    }

    @Test
    public void theSharedGlassPanelStaysFixedForTheVideoSheets() throws Exception {
        // The indigo glass panel drawable is shared with the VOD control sheet and other
        // video sheets, whose backdrop is video and must stay dark: the live panel is
        // themed at runtime on its own instance, the shared drawable is untouched.
        String panel = read("src/mobile/res/drawable/shape_dialog_control_glass_panel.xml");
        assertTrue(panel.contains("#E62F315E"));
        String dialog = read("src/mobile/java/com/github/maoyingshi/osc/tv/ui/dialog/LiveControlDialog.java");
        assertTrue(dialog.contains("binding.getRoot().setBackground(LiveTvTheme.panelBackground(tokens, density));"));
    }

    // ------------------------------------------------------------------ 工具

    private static void assertContrastAtLeast(String pair, int foreground, int background, double minimum) {
        double ratio = contrast(foreground, background);
        assertTrue(pair + " is " + String.format("%.2f", ratio) + ":1, below " + minimum + ":1",
                ratio >= minimum);
    }

    /** WCAG 2.x relative-luminance contrast; ignores alpha (all pairs here are opaque). */
    static double contrast(int foreground, int background) {
        double lumForeground = luminance(foreground);
        double lumBackground = luminance(background);
        double lighter = Math.max(lumForeground, lumBackground);
        double darker = Math.min(lumForeground, lumBackground);
        return (lighter + 0.05) / (darker + 0.05);
    }

    static double luminance(int color) {
        double r = channel(((color >> 16) & 0xFF) / 255.0);
        double g = channel(((color >> 8) & 0xFF) / 255.0);
        double b = channel((color & 0xFF) / 255.0);
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    static double channel(double value) {
        return value <= 0.03928 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
    }

    private static String bodyOf(String source, String signature) {
        int start = source.indexOf(signature);
        assertTrue("missing " + signature, start >= 0);
        int depth = 0;
        for (int index = source.indexOf('{', start); index < source.length(); index++) {
            char current = source.charAt(index);
            if (current == '{') depth++;
            else if (current == '}' && --depth == 0) return source.substring(start, index + 1);
        }
        return "";
    }

    private static String read(String path) throws Exception {
        Path root = Files.isDirectory(Path.of("src", "main", "java")) ? Path.of(".") : Path.of("app");
        return Files.readString(root.resolve(path), StandardCharsets.UTF_8);
    }
}
