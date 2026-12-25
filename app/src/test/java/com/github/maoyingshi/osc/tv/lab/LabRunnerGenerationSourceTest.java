package com.github.maoyingshi.osc.tv.lab;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * 服务停启竞态不变量（源码形态锁定，设备行为未验证）：
 * 同 key 停/启串行化且带代次，旧 waiter 的迟到 untrack/onExit 按代次丢弃，
 * 注册表 untrack/trackGroup 按 pid 校验，市场迁入持锁且不删已装/运行中包。
 */
public class LabRunnerGenerationSourceTest {

    private static String read(String relative) throws Exception {
        Path path = Paths.get(relative);
        if (!Files.exists(path)) path = Paths.get("app", relative);
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }

    private static String runner() throws Exception {
        return read("src/main/java/com/github/maoyingshi/osc/tv/lab/LabRunner.java");
    }

    private static String procManager() throws Exception {
        return read("src/main/java/com/github/maoyingshi/osc/tv/lab/LabProcManager.java");
    }

    private static String market() throws Exception {
        return read("src/main/java/com/github/maoyingshi/osc/tv/vodplus/VpMarketActivity.java");
    }

    @Test
    public void stopBumpsGenerationUnderKeyLock() throws Exception {
        String src = runner();
        int stop = src.indexOf("public static void stop(String key)");
        int lock = src.indexOf("synchronized (lockFor(key))", stop);
        int bump = src.indexOf("nextGeneration(key)", stop);
        assertTrue(stop >= 0 && lock > stop && bump > lock);
    }

    @Test
    public void startSerializesAndCapturesGeneration() throws Exception {
        String src = runner();
        int start = src.indexOf("public static Process runShellCommand");
        int lock = src.indexOf("synchronized (lockFor(key))", start);
        int generation = src.indexOf("long generation = nextGeneration(key)", start);
        int pump = src.indexOf("pump(process, key, command, listener, generation", start);
        assertTrue(start >= 0 && lock > start && generation > lock && pump > generation);
    }

    @Test
    public void waiterDiscardsStaleGenerationAndConditionalUntrack() throws Exception {
        String src = runner();
        assertTrue(src.contains("if (!isCurrentGeneration(key, generation)) return;"));
        assertTrue(src.contains("STDIN.remove(key, stdin)"));
        String waiter = src.substring(src.indexOf("RUNNING.remove(key, process)"));
        assertFalse("waiter must not unconditionally remove stdin",
                waiter.contains("STDIN.remove(key);"));
        assertTrue(src.contains("LabProcManager.untrackIfPid(key, pid)"));
    }

    @Test
    public void registryValidatesPidBeforeTouchingEntry() throws Exception {
        String src = procManager();
        assertTrue(src.contains("public static synchronized boolean untrackIfPid"));
        assertTrue(src.contains("if (entryPid != pgid) return false;"));
        assertTrue("stopAll must go through generation-aware stop",
                src.contains("LabRunner.stopAll();"));
    }

    @Test
    public void marketAdoptionNeverDeletesInstalledOrRunningPackage() throws Exception {
        String src = market();
        int adopt = src.indexOf("private void adoptDownloaded(Entry e)");
        int end = src.indexOf("private void repairAdoptionAfterCrash", adopt);
        String body = src.substring(adopt, end);
        assertTrue(body.contains("synchronized (MARKET_FS_LOCK)"));
        assertTrue(body.contains("if (!busyId().isEmpty()) return;"));
        assertTrue(body.contains("isLabServiceRunning(registration.labName)"));
        assertFalse("adoption must not deleteTree an existing package dir",
                body.contains("deleteTreeUnder(labRoot, packageDir)"));
        assertTrue("only empty dir may be removed", body.contains("packageDir.delete()"));
    }

    @Test
    public void marketServiceStateRefreshesWhileResumed() throws Exception {
        String src = market();
        assertTrue(src.contains("startServiceTicker()"));
        assertTrue(src.contains("serviceSignature()"));
        assertTrue("stale exit toast suppressed when service running again",
                src.contains("if (!LabRunner.isRunning(key))"));
    }
}
