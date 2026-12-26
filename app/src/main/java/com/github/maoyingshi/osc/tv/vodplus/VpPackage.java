package com.github.maoyingshi.osc.tv.vodplus;

import android.os.Build;
import android.util.Base64;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * .vpm 包校验：ZIP 结构、清单 RSA 签名（SHA256withRSA 签 manifest.json 原文，
 * signer.pub / signature.sig 为 Base64）、逐文件 SHA-256、SDK/ABI/minSdk。
 * 拒绝路径越界、重复条目、未签名文件、超限包。协议见 vodplus-module-dev protocol.md。
 */
public final class VpPackage {

    public static final long MAX_PACKAGE_BYTES = 512L * 1024 * 1024;
    public static final long MAX_UNPACKED_BYTES = 1024L * 1024 * 1024;
    private static final int MAX_ENTRIES = 20000;

    public static final class Verified {
        public VpManifest manifest;
        public String fingerprint;
        /** 已验签的原发布者指纹（publisherTransition），无迁移为 null。 */
        public String previousFingerprint;
        public byte[] manifestBytes;
        /** 全部有效载荷条目（已验哈希），key 为包内路径。 */
        public final Map<String, byte[]> entries = new HashMap<>();
    }

    private VpPackage() {}

    public static Verified verify(File file) throws Exception {
        if (file == null || !file.isFile()) throw new IOException("包文件不存在");
        if (file.length() > MAX_PACKAGE_BYTES) throw new IOException("包超过 512 MiB 上限");
        Map<String, byte[]> entries = new HashMap<>();
        Set<String> seen = new HashSet<>();
        long total = 0;
        try (InputStream in = new FileInputStream(file); ZipInputStream zip = new ZipInputStream(in)) {
            ZipEntry entry;
            int count = 0;
            while ((entry = zip.getNextEntry()) != null) {
                if (++count > MAX_ENTRIES) throw new IOException("包内文件过多");
                String name = entry.getName();
                if (entry.isDirectory()) continue;
                checkPath(name);
                if (!seen.add(name)) throw new IOException("包内有重复文件：" + name);
                byte[] data = readAll(zip, MAX_UNPACKED_BYTES - total);
                total += data.length;
                if (total > MAX_UNPACKED_BYTES) throw new IOException("解包后超过 1 GiB 上限");
                entries.put(name, data);
            }
        }
        byte[] manifestBytes = entries.get("manifest.json");
        byte[] signerBytes = entries.get("signer.pub");
        byte[] signatureBytes = entries.get("signature.sig");
        if (manifestBytes == null) throw new IOException("包内缺少 manifest.json");
        if (signerBytes == null || signatureBytes == null) throw new IOException("包内缺少签名文件");

        JSONObject manifestJson = new JSONObject(new String(manifestBytes, StandardCharsets.UTF_8));
        VpManifest manifest = new VpManifest(manifestJson);
        validateManifest(manifest);

        byte[] publicKeyDer = Base64.decode(new String(signerBytes, StandardCharsets.UTF_8).trim(), Base64.DEFAULT);
        byte[] signature = Base64.decode(new String(signatureBytes, StandardCharsets.UTF_8).trim(), Base64.DEFAULT);
        PublicKey publicKey = KeyFactory.getInstance("RSA")
                .generatePublic(new X509EncodedKeySpec(publicKeyDer));
        Signature verifier = Signature.getInstance("SHA256withRSA");
        verifier.initVerify(publicKey);
        verifier.update(manifestBytes);
        if (!verifier.verify(signature)) throw new IOException("清单签名校验失败");

        JSONObject files = manifestJson.optJSONObject("files");
        if (files == null) throw new IOException("清单缺少 files 哈希表");
        Set<String> signed = new HashSet<>();
        java.util.Iterator<String> keys = files.keys();
        while (keys.hasNext()) {
            String path = keys.next();
            checkPath(path);
            byte[] data = entries.get(path);
            if (data == null) throw new IOException("清单声明的文件缺失：" + path);
            String expected = files.optString(path, "").toLowerCase(java.util.Locale.ROOT);
            String actual = sha256Hex(data);
            if (!expected.equals(actual)) throw new IOException("文件哈希不符：" + path);
            signed.add(path);
        }
        for (String name : entries.keySet()) {
            if (name.equals("manifest.json") || name.equals("signer.pub") || name.equals("signature.sig")) continue;
            if (!signed.contains(name)) throw new IOException("包内有未签名文件：" + name);
        }
        if (!manifest.isFontOnly() && !manifest.hasKind("native")) {
            if (manifest.entry.isEmpty()) throw new IOException("代码模块缺少入口类");
            if (!entries.containsKey("classes.dex")) throw new IOException("代码模块缺少 classes.dex");
        }
        Verified verified = new Verified();
        verified.manifest = manifest;
        verified.manifestBytes = manifestBytes;
        verified.fingerprint = sha256Hex(publicKeyDer);
        verified.previousFingerprint = verifyPublisherTransition(manifest, verified.fingerprint);
        verified.entries.putAll(entries);
        return verified;
    }

    private static void validateManifest(VpManifest m) throws IOException {
        // 直导入口同样走这里：旧正则放行 ".."/"."，id 直接拼目录会穿越到
        // vodplus 根甚至 files 根，卸载/落盘都会打到模块目录之外。
        if (!VpStore.isValidId(m.id)) throw new IOException("模块 ID 不合法");
        if (m.versionCode <= 0) throw new IOException("versionCode 必须为正整数");
        if (m.sdk < 3 || m.sdk > 12) throw new IOException("不支持的模块 SDK：" + m.sdk + "（宿主兼容 3–12）");
        if (m.minSdk > Build.VERSION.SDK_INT) throw new IOException("模块需要 Android API " + m.minSdk);
        String abi = m.abi == null ? "any" : m.abi.trim();
        if (!abi.equals("any") && !abi.isEmpty()) {
            // 只接受匹配当前进程位数的 ABI（SUPPORTED_ABIS 首项为进程 ABI）。
            boolean match = Build.SUPPORTED_ABIS.length > 0 && Build.SUPPORTED_ABIS[0].equals(abi);
            if (!match) throw new IOException("模块架构不符：" + abi);
        }
    }

    /**
     * 发布者迁移凭证（移植自 vodplus-host-integration sample ModulePackage）：
     * 原发布者私钥对 "VodPlus VPM publisher v1\n<id>\n<新指纹>" 的签名，
     * 只对指定模块与新公钥有效。返回原发布者指纹。
     */
    private static String verifyPublisherTransition(VpManifest manifest, String signer) throws Exception {
        if (!manifest.raw.has("publisherTransition")) return null;
        JSONObject proof = manifest.raw.getJSONObject("publisherTransition");
        byte[] previous = Base64.decode(proof.getString("publicKey"), Base64.DEFAULT);
        byte[] signature = Base64.decode(proof.getString("signature"), Base64.DEFAULT);
        Signature verifier = Signature.getInstance("SHA256withRSA");
        verifier.initVerify(KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(previous)));
        String binding = "VodPlus VPM publisher v1\n" + manifest.id + "\n" + signer;
        verifier.update(binding.getBytes(StandardCharsets.UTF_8));
        if (!verifier.verify(signature)) throw new IOException("模块发布者迁移凭证无效");
        return sha256Hex(previous);
    }

    private static void checkPath(String name) throws IOException {
        if (name == null || name.isEmpty() || name.startsWith("/") || name.contains("\\")
                || name.contains("..") || name.contains("//")) {
            throw new IOException("包内路径不合法：" + name);
        }
    }

    private static byte[] readAll(InputStream in, long limit) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[64 * 1024];
        int read;
        while ((read = in.read(buffer)) != -1) {
            out.write(buffer, 0, read);
            if (out.size() > limit) throw new IOException("解包后超过 1 GiB 上限");
        }
        return out.toByteArray();
    }

    public static String sha256Hex(byte[] data) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(data);
        StringBuilder sb = new StringBuilder(digest.length * 2);
        for (byte b : digest) sb.append(String.format(java.util.Locale.ROOT, "%02x", b));
        return sb.toString();
    }
}
