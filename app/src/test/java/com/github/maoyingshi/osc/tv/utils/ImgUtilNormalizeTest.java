package com.github.maoyingshi.osc.tv.utils;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class ImgUtilNormalizeTest {

    @Test
    public void normalizeUrl_trimsWhitespace() {
        assertEquals("https://example.com/a.jpg",
                ImgUtil.normalizeUrl("  https://example.com/a.jpg  "));
    }

    @Test
    public void normalizeUrl_protocolRelativeGetsHttps() {
        assertEquals("https://cdn.example.com/a.jpg",
                ImgUtil.normalizeUrl("//cdn.example.com/a.jpg"));
        assertEquals("https://cdn.example.com/a.jpg",
                ImgUtil.normalizeUrl("  //cdn.example.com/a.jpg "));
    }

    @Test
    public void normalizeUrl_dataUrlReturnsEmpty() {
        assertEquals("", ImgUtil.normalizeUrl("data:image/png;base64,iVBORw0KGgo="));
    }

    @Test
    public void normalizeUrl_nullAndBlankReturnEmpty() {
        assertEquals("", ImgUtil.normalizeUrl(null));
        assertEquals("", ImgUtil.normalizeUrl(""));
        assertEquals("", ImgUtil.normalizeUrl("   "));
    }

    @Test
    public void normalizeUrl_keepsDirectivesAndPlainUrls() {
        assertEquals("https://example.com/a.jpg@Referer=https://example.com/",
                ImgUtil.normalizeUrl("https://example.com/a.jpg@Referer=https://example.com/"));
    }
}
