package com.github.maoyingshi.osc.tv.vodplus;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;

/**
 * 市场包「暂存 -> 备份旧版 -> 换入新版」中断后的启动恢复。
 *
 * <p>换入顺序（VpMarketActivity.swapIntoPlace）：旧目录改名为
 * {@code .backup-<目标名>}，暂存目录改名为目标，成功后删备份。
 * 进程在「旧目录已改名、暂存未换入」之间被杀时，目标缺失、备份是
 * 旧版的唯一副本；旧启动清理无条件删 {@code .backup-*} 会把旧版
 * 一并清掉，包凭空消失。这里改为先恢复后清理：
 *
 * <ul>
 *   <li>目标缺失：备份改名回目标（回滚到旧版，未完成的更新作废，
 *       用户可重新更新）；改名失败则保留备份，下次启动再试，绝不删。</li>
 *   <li>目标已存在：新版已换入，备份只是被取代的旧副本，删除。</li>
 * </ul>
 *
 * <p>与安装/卸载/迁入共用同一把文件系统锁（{@link #LOCK}），
 * App 启动恢复与市场页清理、正在进行的换入互斥，不会删到
 * 正在回滚的备份。只处理名字合法（市场 id / 实验室包名白名单
 * 同口径）的备份，符号链接一律不碰，防路径穿越与误删。
 */
public final class MarketSwapRecovery {

    /** 市场/实验室包目录文件系统锁：安装换入、卸载、迁入、恢复共用。 */
    public static final Object LOCK = new Object();

    static final String BACKUP_PREFIX = ".backup-";
    static final String STAGING_PREFIX = ".staging-";

    private MarketSwapRecovery() {
    }

    static String backupName(String destName) {
        return BACKUP_PREFIX + destName;
    }

    /** 备份名对应的目标名；非法（空、含分隔符/连续点、超长）返回 null。 */
    static String destNameForBackup(String backupName) {
        if (backupName == null || !backupName.startsWith(BACKUP_PREFIX)) return null;
        String dest = backupName.substring(BACKUP_PREFIX.length());
        return isValidDestName(dest) ? dest : null;
    }

    /** 与 VpMarketActivity.isValidId 同口径：字母数字开头，只许 ._-，无连续点，<=64。 */
    private static boolean isValidDestName(String name) {
        if (name == null || name.isEmpty() || name.length() > 64) return false;
        if (name.contains("..")) return false;
        char first = name.charAt(0);
        if (!isAlphaNumeric(first)) return false;
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (!isAlphaNumeric(c) && c != '.' && c != '_' && c != '-') return false;
        }
        return true;
    }

    private static boolean isAlphaNumeric(char c) {
        return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    }

    /**
     * 恢复给定根目录（实验室根、市场根）下的全部中断备份。
     *
     * @return 成功回滚恢复的旧版个数（目标缺失且备份改名回去的）。
     */
    public static int recoverBackups(File... roots) {
        synchronized (LOCK) {
            int restored = 0;
            if (roots == null) return 0;
            for (File root : roots) {
                if (root == null || !root.isDirectory()) continue;
                File[] children = root.listFiles();
                if (children == null) continue;
                for (File child : children) {
                    if (recoverBackup(root, child)) restored++;
                }
            }
            return restored;
        }
    }

    /**
     * 处理单个 {@code .backup-*}：目标缺失则改名恢复（返回 true），
     * 目标已存在则删除被取代的备份（返回 false），非法/链接/失败
     * 一律保留不动（返回 false）。
     */
    static boolean recoverBackup(File root, File backup) {
        if (root == null || backup == null) return false;
        String destName = destNameForBackup(backup.getName());
        if (destName == null) return false;
        // 备份必须是 root 的直接子项，且本身不是符号链接：
        // 链接指向的外部目录绝不改名/删除。
        File parent = backup.getAbsoluteFile().getParentFile();
        if (parent == null
                || !parent.getAbsolutePath().equals(root.getAbsoluteFile().getAbsolutePath())) {
            return false;
        }
        if (Files.isSymbolicLink(backup.toPath())) return false;
        if (!backup.exists()) return false;
        File dest = new File(root, destName);
        boolean destPresent = dest.exists()
                || Files.exists(dest.toPath(), LinkOption.NOFOLLOW_LINKS);
        if (!destPresent) {
            // 旧版唯一副本：改名回去。失败保留备份，下次启动再恢复。
            return backup.renameTo(dest);
        }
        // 新版已换入：备份是被取代的旧副本，删除（删不干净下次再删）。
        deleteTreeUnder(root, backup);
        return false;
    }

    /** 只删 root 之下的真实路径，符号链接只删链接本身不跟随。 */
    static boolean deleteTreeUnder(File root, File file) {
        if (file == null || !file.exists()) return true;
        try {
            String rootPath = root.getCanonicalPath();
            String filePath = file.getCanonicalPath();
            if (!filePath.startsWith(rootPath + File.separator)) return false;
        } catch (IOException e) {
            return false;
        }
        return deleteTree(file);
    }

    private static boolean deleteTree(File file) {
        if (file == null || !file.exists()) return true;
        boolean ok = true;
        if (file.isDirectory() && !Files.isSymbolicLink(file.toPath())) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) ok = deleteTree(child) && ok;
            }
        }
        return file.delete() && ok;
    }
}
