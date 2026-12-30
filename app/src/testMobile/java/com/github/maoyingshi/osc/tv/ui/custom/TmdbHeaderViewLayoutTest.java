package com.github.maoyingshi.osc.tv.ui.custom;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class TmdbHeaderViewLayoutTest {

    @Test
    public void headerShowsSmartRecommendationReasonOnCardFocus() throws Exception {
        Path sourcePath = findMainJavaPath().resolve(Path.of("com", "github", "maoyingshi", "osc", "tv", "ui", "custom", "TmdbHeaderView.java"));
        String source = new String(Files.readAllBytes(sourcePath), StandardCharsets.UTF_8);

        assertTrue("Smart recommendation row must listen for focus changes",
                source.contains("personalAiRecommendationAdapter.setOnItemFocusListener(this::showAiRecommendationReason);"));
        assertTrue("Smart recommendation focus must update the visible reason text",
                source.contains("private void showAiRecommendationReason(TmdbItem item, boolean focused)"));
        assertTrue("Smart recommendation reason should use the localized preview string",
                source.contains("getString(R.string.ai_recommendation_reason_preview"));
        assertTrue("Smart recommendation reason must be cleared when the row is hidden",
                source.contains("showAiRecommendationReason(null, false);"));
    }

    @Test
    public void headerLayoutPlacesSmartRecommendationReasonBelowSmartRow() throws Exception {
        Path layoutPath = findMainResPath().resolve(Path.of("layout", "view_tmdb_header.xml"));
        String layout = new String(Files.readAllBytes(layoutPath), StandardCharsets.UTF_8);
        int smartList = layout.indexOf("@+id/tmdbPersonalAiRecommendations");
        int reason = layout.indexOf("@+id/tmdbPersonalAiReason");
        int nextSection = layout.indexOf("@+id/tmdbOmdbRatingsLabel");

        assertTrue("Header layout must contain the smart recommendation row", smartList >= 0);
        assertTrue("Header layout must contain the smart recommendation reason text", reason > smartList);
        assertTrue("Smart recommendation reason should appear before the next section", nextSection > reason);
    }

    @Test
    public void recommendationAdapterDispatchesFocusForAlreadyFocusedCards() throws Exception {
        Path sourcePath = findMainJavaPath().resolve(Path.of("com", "github", "maoyingshi", "osc", "tv", "ui", "adapter", "TmdbRecommendationAdapter.java"));
        String source = new String(Files.readAllBytes(sourcePath), StandardCharsets.UTF_8);

        assertTrue("Recommendation adapter must dispatch focus when a focused card is rebound",
                source.contains("if (itemView.hasFocus() && focusListener != null) focusListener.onItemFocus(item, true);"));
    }

    @Test
    public void fusionPlaybackControlsRethemeMovedTextAndIcons() throws Exception {
        Path sourcePath = findMainJavaPath().resolve(Path.of("com", "github", "maoyingshi", "osc", "tv", "ui", "custom", "TmdbHeaderView.java"));
        String source = new String(Files.readAllBytes(sourcePath), StandardCharsets.UTF_8);
        int refreshMethod = source.indexOf("public void refreshTheme()");
        int tintMethod = source.indexOf("private void tintTree(View view, int color)");

        assertTrue("Header view must expose a theme refresh for playback controls moved in later", refreshMethod >= 0);
        assertTrue("refreshTheme must re-run the current header theme", source.indexOf("applyTheme();", refreshMethod) > refreshMethod);
        assertTrue(sourcePath + " is missing tintTree", tintMethod >= 0);
        assertTrue("Tinting moved playback labels must clear old white text shadows",
                source.indexOf("clearTextShadow(textView);", tintMethod) > tintMethod);
        assertTrue("Tinting moved playback controls must recolor image buttons",
                source.indexOf("imageView.setColorFilter(color)", tintMethod) > tintMethod);
        assertTrue("Non-fusion cinema playback controls must match section title color after header theme refresh",
                source.contains("styleTmdbPlaybackControls(primary);"));
        assertTrue("Non-fusion playback control styling must tint moved labels and icons",
                source.contains("private void styleTmdbPlaybackControls(int textColor)")
                        && source.contains("tintTree(controls, textColor);"));
        assertTrue("Playback controls must follow the three-state resolver (follow-global / explicit dark / explicit light)",
                source.contains("return Setting.resolveTmdbDetailLightTheme(currentDetailThemeMode(), isSystemNight());")
                        && source.contains("public boolean isCurrentDetailLightTheme()")
                        && source.indexOf("return resolveLightTheme();",
                                source.indexOf("public boolean isCurrentDetailLightTheme()"))
                                > source.indexOf("public boolean isCurrentDetailLightTheme()"));
        assertTrue("Section title colour must come from the resolved light/dark header palette, not a fixed dark ink",
                source.contains("return headerColorsFor(resolveLightTheme()).primary();"));
        assertFalse("Backdrop/fullscreen poster mode must no longer force the dark surface",
                source.contains("if (backdropSurfaceMode) return false;")
                        || source.contains("0xFF15222B"));
    }

    @Test
    public void cinemaPlaybackActionsFollowResolvedLightDarkPalette() throws Exception {
        Path sourcePath = findMainJavaPath().resolve(Path.of("com", "github", "maoyingshi", "osc", "tv", "ui", "custom", "TmdbHeaderView.java"));
        String source = new String(Files.readAllBytes(sourcePath), StandardCharsets.UTF_8);
        int tintMethod = source.indexOf("private void tintAction(int id, int style)");
        int cinemaBranch = source.indexOf(
                "if (style == Setting.DETAIL_STYLE_CINEMA && !backdropSurfaceMode && !Setting.isFusionDetailPage())",
                tintMethod);

        assertTrue(sourcePath + " is missing tintAction", tintMethod >= 0);
        assertTrue("Cinema playback actions keep their palette branch in both resolved modes", cinemaBranch > tintMethod);
        assertTrue("Cinema palette must be built from the resolved light/dark tokens, not a fixed light palette",
                source.indexOf("boolean light = resolveLightTheme();", tintMethod) > tintMethod
                        && source.indexOf("TmdbCinemaTheme.fromTokens(detailThemeTokens(light), light)", cinemaBranch) > cinemaBranch);
        assertFalse("Header actions must not pin the fixed light/dark cinema palettes",
                source.contains("TmdbCinemaTheme.palette("));
        assertTrue("Cinema playback actions should use the palette primary text colour",
                source.indexOf("button.setTextColor(palette.primary());", cinemaBranch) > cinemaBranch);
        assertTrue("Cinema playback actions need a visible border from the palette",
                source.indexOf("button.setStrokeColor(ColorStateList.valueOf(palette.lineStrong()));", cinemaBranch) > cinemaBranch);
        assertTrue("Cinema playback actions need a solid readable surface",
                source.indexOf("button.setBackgroundTintList(ColorStateList.valueOf(palette.card()));", cinemaBranch) > cinemaBranch);
        assertTrue("Only a dark backdrop keeps the dark glass control colours; light uses a 0xCC surface",
                source.indexOf("boolean darkBackdrop = backdropSurfaceMode && !light;", tintMethod) > tintMethod
                        && source.indexOf("button.setTextColor(darkBackdrop ? COLOR_FUSION_BACKDROP_TEXT : colors.primary());", tintMethod) > tintMethod
                        && source.indexOf("withAlpha(colors.surfaceContainer(), light ? 0xCC : 0xB3)", tintMethod) > tintMethod);
        assertTrue("Playback action buttons should not inherit a translucent state",
                source.indexOf("button.setAlpha(1f);", tintMethod) > tintMethod);
    }

    @Test
    public void ratingChipsUseResolvedLightAndDarkBackdropSurfaces() throws Exception {
        Path sourcePath = findMainJavaPath().resolve(Path.of("com", "github", "maoyingshi", "osc", "tv", "ui", "custom", "TmdbHeaderView.java"));
        String source = new String(Files.readAllBytes(sourcePath), StandardCharsets.UTF_8);
        int applyTheme = source.indexOf("private void applyTheme()");
        int createRating = source.indexOf("private com.google.android.material.textview.MaterialTextView createRatingChip");
        int createSource = source.indexOf("private View createSourceRatingChip");
        int style = source.indexOf("private void styleRatingChipContainer");
        int resolve = source.indexOf("private int resolveRatingChipTextColor");

        assertTrue(sourcePath + " is missing rating chip creation and theme refresh helpers",
                applyTheme >= 0 && createRating >= 0 && createSource >= 0 && style >= 0 && resolve >= 0);
        assertTrue("theme refresh must restyle already-created rating chips after dark/light switches",
                source.indexOf("styleRatingChipContainer(headerRoot.findViewById(R.id.tmdbRatingsContainer));", applyTheme) > applyTheme
                        && source.indexOf("styleRatingChipContainer(headerRoot.findViewById(R.id.tmdbOmdbRatings));", applyTheme) > applyTheme);
        assertTrue("rating chip creation should tag the source color so refresh can keep a readable brand color",
                source.indexOf("chip.setTag(color);", createRating) > createRating
                        && source.indexOf("valueView.setTag(color);", createSource) > createSource);
        assertTrue("light rating chip surfaces must use darkened brand colors instead of yellow/green on white",
                source.indexOf("boolean lightChrome = resolveLightTheme();", style) > style
                        && source.indexOf("boolean lightSurface = lightChrome;", style) > style
                        && source.indexOf("resolveRatingChipTextColor(color, lightSurface)", style) > style
                        && source.indexOf("return 0xFF0F7A4A;", resolve) > resolve
                        && source.indexOf("return 0xFF8A5A00;", resolve) > resolve
                        && source.indexOf("return 0xFFB42318;", resolve) > resolve);
        assertTrue("backdrop rating chips must restyle through the same resolved light/dark container path",
                source.contains("private void styleBackdropSurfaceRatingChips()")
                        && source.indexOf("styleRatingChipContainer(headerRoot.findViewById(R.id.tmdbRatingsContainer));",
                                source.indexOf("private void styleBackdropSurfaceRatingChips()"))
                                > source.indexOf("private void styleBackdropSurfaceRatingChips()"));
        assertFalse("backdrop rating chips must not force white text on a light resolved surface",
                source.contains("chip.setTextColor(backdropSurfaceMode ? COLOR_FUSION_BACKDROP_TEXT")
                        || source.contains("textView.setTextColor(backdropSurfaceMode ? COLOR_FUSION_BACKDROP_TEXT"));
    }

    private static Path findMainJavaPath() {
        Path moduleRelative = Path.of("src", "main", "java");
        if (Files.exists(moduleRelative)) return moduleRelative;
        return Path.of("app", "src", "main", "java");
    }

    private static Path findMainResPath() {
        Path moduleRelative = Path.of("src", "main", "res");
        if (Files.exists(moduleRelative)) return moduleRelative;
        return Path.of("app", "src", "main", "res");
    }
}
