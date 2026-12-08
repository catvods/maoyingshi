package com.github.maoyingshi.osc.tv.metadata;

import org.junit.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import static org.junit.Assert.*;

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner.class)
@org.robolectric.annotation.ConscryptMode(org.robolectric.annotation.ConscryptMode.Mode.OFF)
@org.robolectric.annotation.Config(sdk = 28, application = android.app.Application.class)
public class MetadataImdbContractTest {
    @org.junit.Before public void resetPreferences() {
        com.github.catvod.Init.set(org.robolectric.RuntimeEnvironment.getApplication());
        com.github.catvod.utils.Prefers.getPrefers().edit().clear().commit();
    }
    private static Path sourceFile(String first, String... rest) {
        Path path = Path.of(first, rest);
        return Files.exists(path) ? path : Path.of("..").resolve(path);
    }
    @Test public void genericSessionOwnsImdbWhileLegacyRetainsOtherOmdbRatings() throws Exception {
        String header = Files.readString(sourceFile("app/src/main/java/com/github/maoyingshi/osc/tv/ui/custom/TmdbHeaderView.java"));
        String standalone = Files.readString(sourceFile("app/src/main/java/com/github/maoyingshi/osc/tv/ui/activity/TmdbDetailActivity.java"));
        String mobile = Files.readString(sourceFile("app/src/mobile/java/com/github/maoyingshi/osc/tv/ui/activity/VideoActivity.java"));
        String tv = Files.readString(sourceFile("app/src/leanback/java/com/github/maoyingshi/osc/tv/ui/activity/VideoActivity.java"));
        assertTrue(header.contains("!metadataRatingsOwned.getAsBoolean()"));
        assertTrue(header.contains("\"IMDB\".equals(chip[0]) && !showImdbRating()"));
        assertTrue(mobile.contains("setMetadataRatingsOwned(this::isMetadataSessionBound)"));
        assertTrue(standalone.contains("metadataSession == null || !metadataSession.isBound()"));
        assertTrue(tv.contains("OmdbService.rating(jsonObj) != null && !isMetadataSessionBound()"));
        for (String code : List.of(header, standalone, tv)) {
            assertTrue(code.contains("Rotten Tomatoes"));
            assertTrue(code.contains("Metacritic"));
        }
    }

    @Test public void standaloneRatingsUseDistinctSourcesAndTrustedIdentity() throws Exception {
        String code = Files.readString(sourceFile("app/src/main/java/com/github/maoyingshi/osc/tv/ui/activity/TmdbDetailActivity.java"));
        assertTrue(code.contains("ratingSourceLabel(DetailMetadata.RatingSource source)"));
        assertTrue(code.contains("ratingSourceColor(DetailMetadata.RatingSource source)"));
        assertTrue(code.contains("DetailMetadata.RatingSource.IMDB"));
        assertTrue(code.contains("showImdbRating()"));
        assertTrue(code.contains("OmdbService.rating(body) != null"));
        assertTrue(code.contains("metadataSession.updateTmdb(tmdb, bundle == null ? null : bundle.item(), bundle == null ? null : bundle.detail())"));
        assertTrue(code.contains("policyRevision != MetadataPreferences.policyRevision()"));
    }

    @Test public void imdbIsDefaultRatingOriginButNeverSearchIdentityOrTextOrigin() {
        assertEquals(3, DetailMetadata.Source.values().length);
        var imdb = Arrays.stream(MetadataFieldRules.Origin.values()).filter(o -> o.name().equals("IMDB")).findFirst().orElse(null);
        assertNotNull("IMDb must be a rating origin", imdb);
        for (var field : MetadataFieldRules.Field.values())
            assertEquals(field == MetadataFieldRules.Field.RATING, MetadataFieldRules.supports(field, imdb));
        assertTrue(MetadataFieldRules.defaults().rule(MetadataFieldRules.Field.RATING).order().contains(imdb));
    }

    @Test public void supplementPreferencesAreIndependentAndRevisioned() {
        MetadataPreferences.setEnabled(true);
        MetadataPreferences.setWikidataEnabled(true);
        // IMDb is now derived from the RATING rule order (5b6c89861489): setImdbEnabled was
        // deleted, so the rule order is edited instead of a per-source switch.
        MetadataFieldRules withImdb = MetadataFieldRules.defaults().withRule(MetadataFieldRules.Field.RATING,
                new MetadataFieldRules.Rule(MetadataFieldRules.Mode.AGGREGATE, List.of(
                        MetadataFieldRules.Origin.TMDB, MetadataFieldRules.Origin.DOUBAN,
                        MetadataFieldRules.Origin.BANGUMI, MetadataFieldRules.Origin.IMDB)));
        MetadataFieldRules withoutImdb = MetadataFieldRules.defaults().withRule(MetadataFieldRules.Field.RATING,
                new MetadataFieldRules.Rule(MetadataFieldRules.Mode.AGGREGATE, List.of(
                        MetadataFieldRules.Origin.TMDB, MetadataFieldRules.Origin.DOUBAN,
                        MetadataFieldRules.Origin.BANGUMI)));
        MetadataPreferences.setFieldRules(withImdb);
        assertTrue(MetadataPreferences.isImdbEnabled());
        long before = MetadataPreferences.policyRevision();
        MetadataPreferences.setFieldRules(withoutImdb);
        assertEquals(before + 1, MetadataPreferences.policyRevision());
        assertFalse(MetadataPreferences.isImdbEnabled());
        assertTrue("Wikidata unaffected by IMDb rule change", MetadataPreferences.isWikidataEnabled());
        MetadataPreferences.setFieldRules(withImdb);
        assertTrue(MetadataPreferences.isImdbEnabled());
        MetadataPreferences.setEnabled(false);
        assertFalse(MetadataPreferences.isImdbEnabled());
        assertFalse(MetadataPreferences.isWikidataEnabled());
        MetadataPreferences.setEnabled(true);
    }

    @Test public void sharedBiographyAttributionResourcesExistInBothLocales() throws Exception {
        for (String locale : new String[]{"values", "values-zh-rCN"}) {
            Path path = sourceFile("app/src/main/res", locale, "metadata_enrichment.xml");
            assertTrue("Missing shared enrichment resources", Files.exists(path));
            String xml = Files.readString(path);
            for (String suffix : new String[]{"source", "attribution", "license", "modified", "unmodified", "wikidata"})
assertTrue(suffix, xml.contains("metadata_biography_" + suffix));
        }
    }
}
