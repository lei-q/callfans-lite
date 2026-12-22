package cn.callfans.admin.lite;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/** Node.js 一键安装：版本/哈希清单、下载源、zip 安全解压。 */
class NodeRuntimeInstallerTest {
    @Test
    void manifestSupportsMacWindowsLinuxAndPinnedHashes() {
        for (var t : List.of(
                NodeRuntimeInstaller.target("Mac OS X", "aarch64"),
                NodeRuntimeInstaller.target("Mac OS X", "x86_64"),
                NodeRuntimeInstaller.target("Windows 11", "amd64"),
                NodeRuntimeInstaller.target("Windows 11", "aarch64"),
                NodeRuntimeInstaller.target("Linux", "amd64"),
                NodeRuntimeInstaller.target("Linux", "aarch64"))) {
            assertNotNull(t);
            assertTrue(t.sha256().matches("[0-9a-f]{64}"));
            assertTrue(t.asset().contains("node-v" + NodeRuntimeInstaller.NODE_VERSION + "-"));
            assertTrue(NodeRuntimeInstaller.downloadUrl("mirror", t).startsWith("https://npmmirror.com/mirrors/node/v" + NodeRuntimeInstaller.NODE_VERSION + "/"));
            assertTrue(NodeRuntimeInstaller.downloadUrl("official", t).startsWith("https://nodejs.org/dist/v" + NodeRuntimeInstaller.NODE_VERSION + "/"));
        }
        assertNull(NodeRuntimeInstaller.target("FreeBSD", "amd64"));
        assertTrue(NodeRuntimeInstaller.target("Windows", "amd64").zip());
        assertFalse(NodeRuntimeInstaller.target("Mac OS X", "arm64").zip());
    }

    @Test
    void extractZipStripsTopDirAndRejectsTraversal(@TempDir Path tmp) throws Exception {
        Path clean = tmp.resolve("node.zip");
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(clean))) {
            z.putNextEntry(new ZipEntry("node-v26.15.1-win-x64/"));
            z.closeEntry();
            z.putNextEntry(new ZipEntry("node-v26.15.1-win-x64/node.exe"));
            z.write("MZ".getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
            z.putNextEntry(new ZipEntry("node-v26.15.1-win-x64/node_modules/npm/bin/npm-cli.js"));
            z.write("console.log('npm')".getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
            z.putNextEntry(new ZipEntry("other/ignored.txt"));
            z.write("x".getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
        Path dest = tmp.resolve("out");
        NodeRuntimeInstaller.extractZip(clean, dest, "node-v26.15.1-win-x64");
        assertEquals("MZ", Files.readString(dest.resolve("node.exe")));
        assertTrue(Files.isRegularFile(dest.resolve("node_modules/npm/bin/npm-cli.js")));
        assertFalse(Files.exists(dest.resolve("other/ignored.txt")));
        assertNotNull(NodeRuntimeInstaller.nodeExecutable(dest));

        Path evil = tmp.resolve("evil.zip");
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(evil))) {
            z.putNextEntry(new ZipEntry("node-v26.15.1-win-x64/../../evil.txt"));
            z.write("bad".getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
        assertThrows(IOException.class, () -> NodeRuntimeInstaller.extractZip(evil, tmp.resolve("evil-out"), "node-v26.15.1-win-x64"));
    }

    @Test
    void nodeExecutableLocatesPosixAndWindowsLayouts(@TempDir Path dir) throws Exception {
        assertNull(NodeRuntimeInstaller.nodeExecutable(dir));
        Path posix = dir.resolve("bin/node");
        Files.createDirectories(posix.getParent());
        Files.writeString(posix, "#!/bin/sh\n");
        assertEquals(posix, NodeRuntimeInstaller.nodeExecutable(dir));
        Path win = Files.createTempDirectory(dir, "win");
        Path exe = win.resolve("node.exe");
        Files.writeString(exe, "MZ");
        assertEquals(exe, NodeRuntimeInstaller.nodeExecutable(win));
    }
}
