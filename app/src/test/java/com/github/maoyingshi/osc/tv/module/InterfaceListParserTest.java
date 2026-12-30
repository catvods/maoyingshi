package com.github.maoyingshi.osc.tv.module;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class InterfaceListParserTest {

    /** 用户样本：十二合一清单，完整网址 7 条，截断 2 条，本地 zip 3 条。 */
    private static final String SAMPLE = String.join("\n",
            "十二合一 · 合并接口清单",
            "合并 12 个接口，站点 1083 个（普通 1074 + 配置中心 9）。",
            "接口来源",
            "1    摸鱼       http://www.y456y.com",
            "2    牛二       https://9280.kstore.vip/aiwex.json",
            "3    林中       https://8815.kstore.vip/tvbox/wmz",
            "4    拾光       https://gh-proxy.com/.../xmbjm/svip/main/svip.json",
            "5    easy     https://gh-proxy.com/.../EasyXC/EasyTVbox/main/easytv.jpg",
            "6    无意       https://yc.wya6.cn/wykj.php",
            "7    嗷呜       https://9763.kstore.space/aowu.json",
            "8    潇洒       本地 潇洒.zip",
            "9    天神       本地 TVBox_天神.zip",
            "10   小虎斑      本地 TVBox_嗷呜.zip",
            "11   盒子迷      https://盒子迷.top/禁止贩卖",
            "12   哈基米      https://17264.kstore.space/哈基米.png");

    @Test
    public void sampleParsesSevenAndSkipsFive() {
        InterfaceListParser.Result result = InterfaceListParser.parse(SAMPLE);
        assertNotNull(result);
        assertEquals(7, result.entries.size());
        assertEquals(5, result.skipped);
        assertEquals(2, result.skippedTruncated);
        assertEquals(3, result.skippedLocal);
        assertEquals("摸鱼", result.entries.get(0).name);
        assertEquals("http://www.y456y.com", result.entries.get(0).url);
        assertEquals("哈基米", result.entries.get(6).name);
    }

    @Test
    public void plainUrlsUseHostAsName() {
        InterfaceListParser.Result result = InterfaceListParser.parse(
                "https://a.example.com/x.json\nhttps://b.example.com/y.json\n");
        assertNotNull(result);
        assertEquals(2, result.entries.size());
        assertEquals("a.example.com", result.entries.get(0).name);
    }

    @Test
    public void dollarAndCommaAndMarkdownForms() {
        InterfaceListParser.Result result = InterfaceListParser.parse(String.join("\n",
                "甲$https://a.example.com/1.json",
                "乙,https://b.example.com/2.json",
                "[丙](https://c.example.com/3.json)"));
        assertNotNull(result);
        assertEquals(3, result.entries.size());
        assertEquals("甲", result.entries.get(0).name);
        assertEquals("乙", result.entries.get(1).name);
        assertEquals("丙", result.entries.get(2).name);
    }

    @Test
    public void depotJsonUrlsArray() {
        InterfaceListParser.Result result = InterfaceListParser.parse(
                "{\"urls\":[{\"name\":\"甲\",\"url\":\"https://a.example.com/1.json\"},"
                        + "{\"url\":\"https://b.example.com/2.json\",\"name\":\"乙\"}]}");
        assertNotNull(result);
        assertEquals(2, result.entries.size());
        assertEquals("甲", result.entries.get(0).name);
        assertEquals("乙", result.entries.get(1).name);
    }

    @Test
    public void plainConfigJsonIsNotAList() {
        assertNull(InterfaceListParser.parse(
                "{\"spider\":\"https://a.example.com/spider.jar\",\"sites\":[]}"));
        assertNull(InterfaceListParser.parse("https://only.example.com/one.json"));
        assertNull(InterfaceListParser.parse(""));
        assertNull(InterfaceListParser.parse("没有网址的一段话"));
    }

    @Test
    public void duplicateUrlsDeduped() {
        InterfaceListParser.Result result = InterfaceListParser.parse(String.join("\n",
                "甲 https://a.example.com/1.json",
                "甲副本 https://a.example.com/1.json",
                "乙 https://b.example.com/2.json"));
        assertNotNull(result);
        assertEquals(2, result.entries.size());
    }

    @Test
    public void binaryDetection() {
        assertTrue(InterfaceListParser.looksBinary("abc\0def"));
    }
}
