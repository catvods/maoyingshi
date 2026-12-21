package com.github.maoyingshi.osc.tv.api.loader;

import org.junit.After;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class SpiderLoadErrorsTest {

    @After
    public void tearDown() {
        SpiderLoadErrors.clearAll();
    }

    @Test
    public void fingerprintIsolatesSlotsAndClearAllClears() {
        String slot = "site-a";
        String fp1 = SpiderLoadErrors.fingerprint("https://example.com/a.py?token=x", "{}", "");
        String fp2 = SpiderLoadErrors.fingerprint("https://example.com/b.py", "{}", "");
        SpiderLoadErrors.record(slot, fp1, new IllegalStateException("boom"));
        assertTrue(SpiderLoadErrors.message(slot, fp1).contains("boom"));
        // 同槽位换源（api 变）后旧原因查不到，不串新源。
        assertNull(SpiderLoadErrors.message(slot, fp2));
        // 换配置清场后同指纹也查不到。
        SpiderLoadErrors.clearAll();
        assertNull(SpiderLoadErrors.message(slot, fp1));
        // 指纹不含原文凭据。
        assertFalse(fp1.contains("token"));
    }

    @Test
    public void sanitizeMasksCredentialsEverywhere() {
        String text = "failed https://user:pass@example.com/spider.py?token=abc123&v=2"
                + " password=hunter2 /token/xyz789/ "
                + "Authorization: Bearer abcdefghij "
                + "https://gist.githubusercontent.com/user/0123456789abcdef0123/raw/a.py"
                + " ghp_0123456789abcdefghij";
        String clean = SpiderLoadErrors.sanitize(text);
        for (String secret : new String[]{"pass@", "abc123", "hunter2", "xyz789",
                "abcdefghij", "0123456789abcdef0123", "ghp_0123456789abcdefghij"}) {
            assertFalse(secret, clean.contains(secret));
        }
        assertTrue(clean.contains("v=2"));
        // 普通词不误伤。
        assertEquals("monkey=banana author=someone",
                SpiderLoadErrors.sanitize("monkey=banana author=someone"));
    }

    @Test
    public void describeKeepsModuleGuidanceAndTruncates() {
        RuntimeException root = new RuntimeException("No module named 'numpy'");
        IllegalStateException guidance = new IllegalStateException(
                "该 Python 源需要「Python 扩展」模块，Python 扩展 模块已关闭，请到模块里面打开 Python 扩展 开关",
                root);
        String described = SpiderLoadErrors.describe(
                new RuntimeException("init failed", guidance));
        assertTrue(described.contains("已关闭"));
        assertTrue(described.contains("打开"));
        assertFalse(described.contains("No module"));

        String longText = "x".repeat(500);
        assertTrue(SpiderLoadErrors.describe(new RuntimeException(longText)).length()
                <= SpiderLoadErrors.MAX_MESSAGE_LENGTH + 1);
        assertTrue(SpiderLoadErrors.userText(longText).length()
                <= SpiderLoadErrors.MAX_MESSAGE_LENGTH + 1);
    }

    @Test
    public void describeSanitizesApiInMessage() {
        String described = SpiderLoadErrors.describe(new IllegalStateException(
                "Unable to download https://example.com/a.py?api_key=sekrit"));
        assertFalse(described.contains("sekrit"));
        assertTrue(described.contains("api_key=***"));
    }

    @Test
    public void failureBackoffSkipsInitUntilWindowExpires() {
        String slot = "backoff-site";
        SpiderLoadErrors.clear(slot);
        long now = 1_000_000L;
        SpiderLoadErrors.recordAt(slot, new IllegalStateException("init boom"), now);
        assertEquals("IllegalStateException: init boom", SpiderLoadErrors.message(slot));
        assertTrue(SpiderLoadErrors.shouldSkipInitAt(slot, now + 1_000));
        assertTrue(SpiderLoadErrors.remainingBackoffMs(slot, now + 1_000) > 0);
        assertFalse(SpiderLoadErrors.shouldSkipInitAt(slot, now + 16_000));
        SpiderLoadErrors.clear(slot);
        assertNull(SpiderLoadErrors.message(slot));
    }

    @Test
    public void repeatedFailuresDoubleTheBackoffWindow() {
        String slot = "backoff-double";
        SpiderLoadErrors.clear(slot);
        long now = 2_000_000L;
        SpiderLoadErrors.recordAt(slot, new IllegalStateException("first"), now);
        SpiderLoadErrors.recordAt(slot, new IllegalStateException("second"), now + 16_000);
        // Second window is 30s: still skipping 20s after the second failure.
        assertTrue(SpiderLoadErrors.shouldSkipInitAt(slot, now + 16_000 + 20_000));
        assertFalse(SpiderLoadErrors.shouldSkipInitAt(slot, now + 16_000 + 31_000));
        SpiderLoadErrors.clear(slot);
    }

    @Test
    public void forceRetryClearsBackoffButKeepsReason() {
        String slot = "backoff-force";
        SpiderLoadErrors.clear(slot);
        SpiderLoadErrors.record(slot, new IllegalStateException("boom"));
        assertTrue(SpiderLoadErrors.shouldSkipInit(slot));
        SpiderLoadErrors.forceRetry(slot);
        assertFalse(SpiderLoadErrors.shouldSkipInit(slot));
        assertNotNull(SpiderLoadErrors.message(slot));
        SpiderLoadErrors.clear(slot);
    }

    @Test
    public void emptyHintOnlyAfterThreeDistinctSurfaces() {
        String slot = "empty-streak";
        SpiderLoadErrors.noteContentSuccess(slot);
        assertNull(SpiderLoadErrors.noteEmpty(slot, "home"));
        assertNull(SpiderLoadErrors.noteEmpty(slot, "home"));
        assertNull(SpiderLoadErrors.noteEmpty(slot, "category"));
        assertNotNull(SpiderLoadErrors.noteEmpty(slot, "search"));
        SpiderLoadErrors.noteContentSuccess(slot);
        assertEquals(0, SpiderLoadErrors.emptySurfaceCount(slot));
        assertNull(SpiderLoadErrors.noteEmpty(slot, "search"));
        SpiderLoadErrors.noteContentSuccess(slot);
    }
}
