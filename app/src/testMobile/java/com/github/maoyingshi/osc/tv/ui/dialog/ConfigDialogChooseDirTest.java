package com.github.maoyingshi.osc.tv.ui.dialog;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 配置弹窗的文件选择入口：手机端地址框只留右侧一个文件夹按钮选文件，左侧曾另有
 * 一个选目录的文件夹图标，与右侧长得一样像重复按钮，用户要求去掉、只留右钮；
 * TV 端是两个带文字的按钮（选择 / 选择文件夹），不重复，选目录入口保留。
 *
 * <p>按本仓库既有做法断言源码文本：这两处是纯 UI 接线，起 Activity 才能验证的成本远高于收益。
 */
public class ConfigDialogChooseDirTest {

    private static final String MOBILE = "app/src/mobile/java/com/github/maoyingshi/osc/tv/ui/dialog/ConfigDialog.java";
    private static final String LEANBACK = "app/src/leanback/java/com/github/maoyingshi/osc/tv/ui/dialog/ConfigDialog.java";

    @Test
    public void leanbackExposesDirectoryChooserAndMobileDoesNot() throws Exception {
        String leanback = read(LEANBACK);
        assertTrue("leanback 必须有选目录的处理方法", leanback.contains("private void onChooseDir(View view)"));
        assertTrue("leanback 选目录必须走 showDirectory()，show() 选不到文件夹",
                leanback.contains("FileChooser.from(launcher).showDirectory();"));
        String mobile = read(MOBILE);
        assertFalse("mobile 左侧重复文件夹按钮已去掉，不该再留选目录处理方法",
                mobile.contains("onChooseDir") || mobile.contains("showDirectory()"));
    }

    /** 入口只写方法不接线等于没有，所以单独钉住监听器注册。 */
    @Test
    public void directoryChooserIsWiredToAControl() throws Exception {
        String mobile = read(MOBILE);
        String leanback = read(LEANBACK);
        assertFalse("mobile 地址框不该再有左侧 startIcon 按钮，只留右侧文件夹按钮",
                mobile.contains("setStartIcon"));
        assertTrue("leanback 要把选目录挂到独立按钮",
                leanback.contains("binding.chooseDir.setOnClickListener(this::onChooseDir);"));
        assertTrue("leanback 只有点播配置显示目录入口，避免给直播/壁纸保存无效路径",
                leanback.contains("binding.chooseDir.setVisibility(type == 0 ? View.VISIBLE : View.GONE);"));
    }

    /** 选文件那条路不能被顶掉：本地包 zip 仍然靠它选。 */
    @Test
    public void fileChooserStaysAvailable() throws Exception {
        assertTrue(read(MOBILE).contains("binding.choose.setEndIconOnClickListener(this::onChoose);"));
        assertTrue(read(LEANBACK).contains("binding.choose.setOnClickListener(this::onChoose);"));
    }

    @Test
    public void layoutsProvideTheControlsThoseListenersBindTo() throws Exception {
        String mobile = read("app/src/mobile/res/layout/dialog_config.xml");
        assertFalse("mobile 布局不该再有左侧 startIcon 文件夹图标",
                mobile.contains("app:startIconDrawable="));
        assertTrue("mobile 布局要留右侧 endIcon 文件夹按钮",
                mobile.contains("app:endIconDrawable=\"@drawable/ic_action_choose\""));
        assertTrue("leanback 布局要有 chooseDir 按钮，否则 binding.chooseDir 编译不过",
                read("app/src/leanback/res/layout/dialog_config.xml").contains("android:id=\"@+id/chooseDir\""));
    }

    /**
     * 配置导入要落到不会被系统清理的目录。
     *
     * <p>「同一份内容只存一份」「流会关闭」这些语义由 {@code FileChooserImportTest} 做真实
     * 行为验证，这里只钉住入口和目标目录——那两条是编译期看不出来的接线。
     */
    @Test
    public void configImportUsesPersistentDirectory() throws Exception {
        String chooser = read("app/src/main/java/com/github/maoyingshi/osc/tv/utils/FileChooser.java");
        assertTrue("配置导入必须使用持久化 URI 路径，不能落到可清理 cache",
                chooser.contains("public static String getPersistentPathFromUri(Uri uri)")
                        && chooser.contains("Path.files(\"cat_source_imports\")"));
    }

    /** 选完什么都不发生是最糟的失败方式，用户不知道该重选还是该换包。 */
    @Test
    public void unreadableSelectionTellsTheUser() throws Exception {
        for (String file : new String[]{MOBILE, LEANBACK}) {
            assertTrue(file + " 读不到所选内容时必须给提示，不能静默 return",
                    read(file).contains("Notify.show(R.string.dialog_config_choose_failed);"));
        }
        // 漏 locale 只会在运行时炸，编译期查不出来。
        for (String values : new String[]{"values", "values-zh-rCN", "values-zh-rTW"}) {
            assertTrue(values + " 缺 dialog_config_choose_failed",
                    read("app/src/main/res/" + values + "/strings.xml").contains("\"dialog_config_choose_failed\""));
        }
    }

    private static String read(String file) throws Exception {
        Path root = Files.exists(Path.of("app")) ? Path.of("") : Path.of("..");
        return Files.readString(root.resolve(file), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }
}
