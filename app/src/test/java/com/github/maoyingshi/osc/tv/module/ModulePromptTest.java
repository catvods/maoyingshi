package com.github.maoyingshi.osc.tv.module;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * chaquo 侧 Python 组件提示转四态异常：确证损坏（import 失败后
 * 全量大小扫描带文件名确证）的原因必须原样带进异常，弹窗凭
 * 「确证损坏」标记不被关键文件复检抑制。
 */
public class ModulePromptTest {

    @Test
    public void confirmedCorruptCarriesFileName() {
        IllegalStateException error = new IllegalStateException(
                "该 Python 源需要 Python 组件，Python 组件已损坏"
                        + "（确证损坏：site-packages/numpy/__init__.py：文件缺失），"
                        + "请到组件里面重新下载 Python");
        ModuleUnavailableException unavailable =
                ModulePrompt.pythonExtError(error);
        assertNotNull(unavailable);
        assertEquals(ModuleUnavailableException.State.CORRUPT, unavailable.state);
        assertEquals(ModuleDefinition.PYTHON, unavailable.definition);
        assertTrue(unavailable.reason.startsWith("确证损坏："));
        assertTrue(unavailable.reason.contains("site-packages/numpy/__init__.py"));
        assertTrue(unavailable.reason.contains("文件缺失"));
    }

    @Test
    public void genericStatesStillParse() {
        ModuleUnavailableException unavailable = ModulePrompt.pythonExtError(
                new RuntimeException("wrap",
                        new IllegalStateException(
                                "Python 组件未安装，请到组件里面下载 Python")));
        assertNotNull(unavailable);
        assertEquals(ModuleUnavailableException.State.NOT_INSTALLED,
                unavailable.state);
        assertNull(unavailable.reason);
        assertNull(ModulePrompt.pythonExtError(
                new IllegalStateException("No module named 'foo'")));
    }
}
