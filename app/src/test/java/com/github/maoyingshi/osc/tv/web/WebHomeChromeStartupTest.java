package com.github.maoyingshi.osc.tv.web;

import com.github.maoyingshi.osc.tv.App;
import com.github.maoyingshi.osc.tv.bean.Config;
import com.github.maoyingshi.osc.tv.bean.Site;
import com.github.maoyingshi.osc.tv.setting.Setting;
import com.github.catvod.Init;
import com.github.catvod.utils.Prefers;
import com.google.gson.JsonObject;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Adapted from upstream WebHomeChromeControllerTest: the fork has no
 * mobile HomeActivity/WebHomeChromeController (Flutter home plus
 * WebHomeShellActivity), so the explicit-edge contract is pinned at the
 * shared startup/viewport layer the shell consumes. Only an explicit
 * "edge" request is page fusion; the default edge mode, a style-only
 * update and legacy automatic-edge caches must not opt in.
 */
@RunWith(RobolectricTestRunner.class)
@org.robolectric.annotation.Config(sdk = 33, application = WebHomeChromeStartupTest.TestApp.class)
public class WebHomeChromeStartupTest {
    public static class TestApp extends App {
        @Override public void onCreate() { Init.set(this); }
    }

    private final Site site = new Site();
    private final Config config = new Config();

    @Before public void setUp() {
        Setting.putWebHomeFullscreen(true);
        site.setKey("test");
        site.setHomePage("https://example.org/");
        config.setHome(site.getKey());
        config.setUrl("https://example.org/config");
        Prefers.remove("web_home_startup_config_url");
        Prefers.remove("web_home_startup_home_key");
        Prefers.remove("web_home_startup_chrome");
        Prefers.remove("web_home_startup_user_chrome");
        Prefers.remove("web_home_startup_explicit_edge");
    }

    private static boolean requestsFusion(JsonObject chrome) {
        return chrome != null && chrome.has("mode")
                && WebHomeChrome.EDGE.equalsIgnoreCase(chrome.get("mode").getAsString());
    }

    @Test public void defaultSiteChromeDoesNotOptInToFusion() {
        assertFalse(requestsFusion(WebHomeChromeStartup.resolve(config, site)));
        WebHomeChromeStartup.remember(config, site);
        JsonObject restored = WebHomeChromeStartup.restore(config);
        assertNotNull(restored);
        assertFalse(requestsFusion(restored));
    }

    @Test public void explicitSiteEdgeSurvivesStartup() {
        site.setChromeMode(WebHomeChrome.EDGE);
        assertTrue(requestsFusion(WebHomeChromeStartup.resolve(config, site)));
        WebHomeChromeStartup.remember(config, site);
        assertTrue(requestsFusion(WebHomeChromeStartup.restore(config)));
    }

    @Test public void styleOnlyUpdateDoesNotOptInToFusion() {
        JsonObject request = new JsonObject();
        request.addProperty("statusBarStyle", "dark");
        request.addProperty("startup", true);
        WebHomeChromeStartup.remember(config, site, request);
        JsonObject restored = WebHomeChromeStartup.restore(config);
        assertNotNull(restored);
        assertFalse(requestsFusion(restored));
        assertFalse(requestsFusion(WebHomeChromeStartup.resolve(config, site)));
    }

    @Test public void explicitPageEdgeIsRememberedAsFusion() {
        JsonObject request = new JsonObject();
        request.addProperty("mode", WebHomeChrome.EDGE);
        WebHomeChromeStartup.remember(config, site, request);
        assertTrue(requestsFusion(WebHomeChromeStartup.restore(config)));
        assertTrue(requestsFusion(WebHomeChromeStartup.resolve(config, site)));
    }

    @Test public void legacyAutomaticEdgeCacheDoesNotOptInToFusion() {
        Prefers.put("web_home_startup_config_url", config.getUrl());
        Prefers.put("web_home_startup_home_key", site.getKey());
        JsonObject cached = new JsonObject();
        cached.addProperty("mode", WebHomeChrome.EDGE);
        Prefers.put("web_home_startup_chrome", cached.toString());
        JsonObject restored = WebHomeChromeStartup.restore(config);
        assertNotNull(restored);
        assertFalse(requestsFusion(restored));
    }

    @Test public void insetByContainerReportsOnlyOverlapAfterNativePadding() {
        WebHomeViewport viewport = WebHomeViewport.fixed(42, 28, 24, 64, WebHomeChrome.EDGE);
        WebHomeViewport inset = viewport.insetByContainer();
        assertEquals(0, inset.getSafeTop());
        assertEquals(0, inset.getSafeRight());
        assertEquals(0, inset.getSafeBottom());
        assertEquals(0, inset.getSafeLeft());
        assertEquals(WebHomeChrome.EDGE, inset.getChromeMode());
        assertFalse(inset.isSystemBarsHidden());
    }
}
