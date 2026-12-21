package com.github.maoyingshi.osc.tv.utils;

import org.junit.Test;

import java.io.File;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class AppBackupTest {

    @Test
    public void newBackupsUseShortPrefix() {
        String name = AppBackup.fileName();
        assertTrue(name.matches("bak-\\d{8}-\\d{4}\\.zip"));
    }

    @Test
    public void recognizesCurrentAndLegacyBackupNames() {
        assertTrue(AppBackup.isBackupZipName("bak-20260718-2226.zip"));
        assertTrue(AppBackup.isBackupZipName("webhtv-backup-20260718-2226.zip"));
        assertTrue(AppBackup.isBackupManifestName("bak-20260718-2226.json"));
        assertTrue(AppBackup.isBackupManifestName("webhtv-backup-20260718-2226.json"));
        assertFalse(AppBackup.isBackupZipName("backup-20260718-2226.zip"));
    }

    @Test
    public void sortsCurrentAndLegacyNamesByTimestamp() {
        assertEquals("20260718-2226", AppBackup.backupSortKey("bak-20260718-2226.zip"));
        assertEquals("20260718-2225", AppBackup.backupSortKey("webhtv-backup-20260718-2225.zip"));
    }

    @Test
    public void partialBackupsAreMarkedAndRecognized() {
        String name = AppBackup.fileName(true);

        assertTrue(name.matches("bak-\\d{8}-\\d{4}-partial\\.zip"));
        assertTrue(AppBackup.isBackupZipName(name));
        assertTrue(AppBackup.isPartialBackupName(name));
        assertFalse(AppBackup.isPartialBackupName("bak-20260718-2226.zip"));
    }

    @Test
    public void partialSortKeyUsesTimestampAndCompleteWinsTies() {
        String complete = "bak-20260718-2226.zip";
        String partial = "bak-20260718-2226-partial.zip";

        assertEquals("20260718-2226", AppBackup.backupSortKey(partial));
        assertTrue(AppBackup.compareBackupNames(complete, partial) > 0);
        assertTrue(AppBackup.compareBackupNames("bak-20260718-2227-partial.zip", complete) > 0);
    }

    @Test
    public void userDataDirectoriesAreCapturedAndRuntimeStateIsNot() {
        for (String path : new String[]{
                "home_themes/user-abc.rfwtxt", "theme_fonts/userfont-abc.ttf",
                "plugins/pkg/script.js", "fonts/danmaku.ttf",
                "localSource/sites.json", "cat_source_imports/abc.json",
                "lab_local_config.json", "lab/pkg/rootfs/usr/bin/tool",
                "lab/pkg/bin/cmd", "mpv/mpv.conf", "wallpaper_custom/bg.jpg"}) {
            assertFalse(path, AppBackup.skipAppFileRelative(path, false));
        }
        // lab/bin 的包命令链接保留，运行时普通文件与缓存/状态不进备份。
        assertFalse(AppBackup.skipAppFileRelative("lab/bin/cmd", true));
        for (String path : new String[]{
                "lab/bin/7zz", "lab/bin/proot/proot", "lab_cache/lab_config_cache.json",
                "lab_process_state.json", "plugin-bundle-tmp/x", "wallpaper_cache/bg.jpg",
                "mpv/subfont.ttf", "webdav-settings.enc", "lan-mesh-peers.json",
                "node/arm64-v8a/node", "realtime_subtitle/model.bin", "so/libx.so"}) {
            assertTrue(path, AppBackup.skipAppFileRelative(path, false));
        }
        assertTrue(AppBackup.skipAppFileRelative("lab/bin/proot/loader", true));
    }

    @Test
    public void createdBackupExposesFileAndWarningState() {
        File file = new File("backup.zip");
        AppBackup.CreatedBackup complete = new AppBackup.CreatedBackup(file, new AppBackup.CreateResult(""));
        AppBackup.CreatedBackup partial = new AppBackup.CreatedBackup(file, new AppBackup.CreateResult("warning"));

        assertSame(file, complete.getFile());
        assertFalse(complete.hasWarning());
        assertTrue(partial.hasWarning());
    }

}
