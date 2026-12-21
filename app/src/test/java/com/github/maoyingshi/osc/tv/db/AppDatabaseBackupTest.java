package com.github.maoyingshi.osc.tv.db;

import com.github.maoyingshi.osc.tv.utils.AppBackup;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AppDatabaseBackupTest {

    @Test
    public void publishesCompletedBackupByReplacingTheTarget() throws Exception {
        Path directory = Files.createTempDirectory("webhtv-backup-");
        File temporary = directory.resolve(".backup.tmp").toFile();
        File target = directory.resolve("bak-20260720-1200.zip").toFile();
        try {
            Files.writeString(temporary.toPath(), "new", StandardCharsets.UTF_8);
            Files.writeString(target.toPath(), "old", StandardCharsets.UTF_8);

            AppDatabase.publishBackup(temporary, target);

            assertEquals("new", Files.readString(target.toPath(), StandardCharsets.UTF_8));
            assertFalse(temporary.exists());
            assertFalse(AppBackup.isBackup(directory.resolve(".backup.tmp").toFile()));
        } finally {
            Files.deleteIfExists(temporary.toPath());
            Files.deleteIfExists(target.toPath());
            Files.deleteIfExists(directory);
        }
    }

    @Test
    public void cleanOldKeepsCompleteAndPartialBackupsSeparately() throws Exception {
        Path directory = Files.createTempDirectory("webhtv-backup-retention-");
        File oldestPartial = directory.resolve("bak-20260720-1300-partial.zip").toFile();
        File newestPartial = directory.resolve("bak-20260720-1301-partial.zip").toFile();
        try {
            for (int i = 0; i < 8; i++) {
                File file = directory.resolve(String.format("bak-20260720-12%02d.zip", i)).toFile();
                Files.writeString(file.toPath(), "complete", StandardCharsets.UTF_8);
                assertTrue(file.setLastModified(i + 1L));
            }
            Files.writeString(oldestPartial.toPath(), "partial", StandardCharsets.UTF_8);
            Files.writeString(newestPartial.toPath(), "partial", StandardCharsets.UTF_8);
            assertTrue(oldestPartial.setLastModified(100L));
            assertTrue(newestPartial.setLastModified(101L));

            AppDatabase.cleanOld(directory.toFile());

            int complete = 0;
            int partial = 0;
            File[] files = directory.toFile().listFiles();
            if (files != null) {
                for (File file : files) {
                    if (!AppBackup.isBackup(file)) continue;
                    if (AppBackup.isPartialBackupName(file.getName())) partial++;
                    else complete++;
                }
            }
            assertEquals(7, complete);
            assertEquals(1, partial);
            assertFalse(oldestPartial.exists());
            assertTrue(newestPartial.exists());
        } finally {
            File[] files = directory.toFile().listFiles();
            if (files != null) for (File file : files) Files.deleteIfExists(file.toPath());
            Files.deleteIfExists(directory);
        }
    }

    @Test
    public void trimBackupsEnforcesTotalSizeCapKeepingNewest() throws Exception {
        Path directory = Files.createTempDirectory("webhtv-backup-cap-");
        try {
            java.util.List<File> items = new java.util.ArrayList<>();
            for (int i = 0; i < 4; i++) {
                File file = directory.resolve(String.format("bak-20260720-12%02d.zip", i)).toFile();
                Files.write(file.toPath(), new byte[100]);
                assertTrue(file.setLastModified(i + 1L));
                items.add(file);
            }
            // 份数上限 7 之内，但总体积上限 250 只容得下最新两份（200）。
            AppDatabase.trimBackups(items, 7, 250);
            assertTrue(items.get(3).exists());
            assertTrue(items.get(2).exists());
            assertFalse(items.get(1).exists());
            assertFalse(items.get(0).exists());
            // 单份超过上限也保留最新一份，不能把唯一备份删掉。
            java.util.List<File> single = new java.util.ArrayList<>(java.util.List.of(items.get(3)));
            AppDatabase.trimBackups(single, 7, 10);
            assertTrue(items.get(3).exists());
        } finally {
            File[] files = directory.toFile().listFiles();
            if (files != null) for (File file : files) Files.deleteIfExists(file.toPath());
            Files.deleteIfExists(directory);
        }
    }

    @Test
    public void autoBackupGateCoalescesPendingRequests() {
        assertTrue(AppDatabase.beginAutoBackup());
        try {
            assertFalse(AppDatabase.beginAutoBackup());
        } finally {
            AppDatabase.finishAutoBackup();
        }
        assertTrue(AppDatabase.beginAutoBackup());
        AppDatabase.finishAutoBackup();
    }
}
