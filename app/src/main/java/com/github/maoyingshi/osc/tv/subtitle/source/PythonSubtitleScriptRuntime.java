package com.github.maoyingshi.osc.tv.subtitle.source;

import com.github.maoyingshi.osc.tv.chaquo.Loader;
import com.github.maoyingshi.osc.tv.module.ModulePrompt;
import com.github.maoyingshi.osc.tv.chaquo.Spider;

import java.util.concurrent.ConcurrentHashMap;

public final class PythonSubtitleScriptRuntime implements SubtitleScriptRuntime {

    private final Loader loader;
    private final ConcurrentHashMap<String, Spider> spiders;

    public PythonSubtitleScriptRuntime() {
        this(new Loader());
    }

    // Python 运行时已内置基础包（2026-12-30），不再有组件把关。

    PythonSubtitleScriptRuntime(Loader loader) {
        this.loader = loader;
        this.spiders = new ConcurrentHashMap<>();
    }

    @Override
    public String init(String sourceKey, String scriptPath, String config) {
        if (sourceKey == null || sourceKey.isBlank()) {
            throw new IllegalArgumentException("sourceKey is empty");
        }
        if (scriptPath == null || scriptPath.isBlank()) {
            throw new IllegalArgumentException("scriptPath is empty");
        }
        Spider previous = spiders.remove(sourceKey);
        destroy(previous);
        Spider spider;
        try {
            spider = loader.spider(scriptPath);
        } catch (Throwable error) {
            ModulePrompt.showPythonExtIfNeeded(error);
            throw error;
        }
        spiders.put(sourceKey, spider);
        try {
            return spider.subtitleInit(config);
        } catch (Throwable error) {
            spiders.remove(sourceKey, spider);
            destroy(spider);
            ModulePrompt.showPythonExtIfNeeded(error);
            throw error;
        }
    }

    @Override
    public String search(String sourceKey, String request) {
        try {
            return require(sourceKey).subtitleSearch(request);
        } catch (Throwable error) {
            ModulePrompt.showPythonExtIfNeeded(error);
            throw error;
        }
    }

    @Override
    public String resolve(String sourceKey, String request) {
        try {
            return require(sourceKey).subtitleResolve(request);
        } catch (Throwable error) {
            ModulePrompt.showPythonExtIfNeeded(error);
            throw error;
        }
    }

    @Override
    public void destroy(String sourceKey) {
        destroy(spiders.remove(sourceKey));
    }

    public void destroyAll() {
        for (String sourceKey : spiders.keySet()) destroy(sourceKey);
    }

    private Spider require(String sourceKey) {
        Spider spider = spiders.get(sourceKey);
        if (spider == null) throw new IllegalStateException("Subtitle source is not initialized: " + sourceKey);
        return spider;
    }

    private static void destroy(Spider spider) {
        if (spider == null) return;
        try {
            spider.destroy();
        } catch (Throwable ignored) {
        }
    }
}
