package com.github.maoyingshi.osc.tv.subtitle.source;

import com.github.maoyingshi.osc.tv.App;
import com.github.maoyingshi.osc.tv.chaquo.Loader;
import com.github.maoyingshi.osc.tv.module.ModuleDefinition;
import com.github.maoyingshi.osc.tv.module.ModuleManager;
import com.github.maoyingshi.osc.tv.module.ModulePrompt;
import com.github.maoyingshi.osc.tv.module.ModuleUnavailableException;
import com.github.maoyingshi.osc.tv.chaquo.Spider;

import java.util.concurrent.ConcurrentHashMap;

public final class PythonSubtitleScriptRuntime implements SubtitleScriptRuntime {

    private final Loader loader;
    private final ConcurrentHashMap<String, Spider> spiders;

    public PythonSubtitleScriptRuntime() {
        this(createLoader());
    }

    /** Python 是可选模块：不可用时按状态明确提示（可点击直达模块页）。 */
    private static Loader createLoader() {
        requirePython();
        return new Loader();
    }

    /** 每次使用重新把关：运行中关/删 Python 后字幕脚本立即回到提示态。 */
    private static void requirePython() {
        try {
            ModuleManager.requireInstalled(App.get(), ModuleDefinition.PYTHON);
        } catch (ModuleUnavailableException unavailable) {
            ModulePrompt.showUnavailableFromForeground(unavailable);
            throw unavailable;
        }
    }

    PythonSubtitleScriptRuntime(Loader loader) {
        this.loader = loader;
        this.spiders = new ConcurrentHashMap<>();
    }

    @Override
    public String init(String sourceKey, String scriptPath, String config) {
        requirePython();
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
        requirePython();
        try {
            return require(sourceKey).subtitleSearch(request);
        } catch (Throwable error) {
            ModulePrompt.showPythonExtIfNeeded(error);
            throw error;
        }
    }

    @Override
    public String resolve(String sourceKey, String request) {
        requirePython();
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
