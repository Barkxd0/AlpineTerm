package dev.aiwolfie.alpineterm;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import java.net.InetAddress;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.zip.GZIPInputStream;

/** Extracts and prepares the bundled Alpine minirootfs. */
final class Rootfs {
    private static final String MARKER = ".alpterm-rootfs";
    private static final String VERSION = "alpine-3.25.1-v1";

    private Rootfs() {}

    static synchronized void ensure(Context context, File rootfs, File tmp, File prootTmp, File shared) throws IOException {
        mkdirs(tmp);
        mkdirs(prootTmp);
        mkdirs(shared);
        File marker = new File(rootfs, MARKER);
        if (!marker.exists()) {
            File stage = new File(rootfs.getParentFile(), "rootfs.install");
            deleteTree(stage);
            mkdirs(stage);
            try (InputStream in = context.getAssets().open("alpine-rootfs.tar.gz")) {
                extractTarGz(in, stage);
            }
            writeText(new File(stage, MARKER), VERSION);
            if (!stage.renameTo(rootfs))
                throw new IOException("Cannot install Alpine over an existing filesystem");
        }
        File etc = new File(rootfs, "etc");
        mkdirs(etc);
        File resolver = new File(etc, "resolv.conf");
        File previous = new File(context.getFilesDir(), "auto-dns");
        String dns = "";
        ConnectivityManager cm = context.getSystemService(ConnectivityManager.class);
        LinkProperties network = cm == null ? null : cm.getLinkProperties(cm.getActiveNetwork());
        if (network != null) {
            for (InetAddress server : network.getDnsServers())
                dns += "nameserver " + server.getHostAddress() + "\n";
        }
        if (dns.isEmpty()) dns = "nameserver 1.1.1.1\nnameserver 8.8.8.8\n";
        boolean update = !resolver.exists();
        if (!update && previous.exists() && !Files.isSymbolicLink(resolver.toPath())) {
            byte[] last = Files.readAllBytes(previous.toPath());
            update = !java.util.Arrays.equals(last, dns.getBytes(StandardCharsets.UTF_8))
                    && java.util.Arrays.equals(last, Files.readAllBytes(resolver.toPath()));
        }
        if (update) {
            writeText(resolver, dns);
            writeText(previous, dns);
        }
        File hosts = new File(etc, "hosts");
        if (!hosts.exists()) writeText(hosts, "127.0.0.1 localhost alpine\n");
        File notified = new File(context.getFilesDir(), "picker-ready");
        if (!notified.exists()) {
            try {
                context.getContentResolver().notifyChange(
                        android.provider.DocumentsContract.buildRootsUri(AlpineDocuments.AUTHORITY), null);
                notified.createNewFile();
            } catch (IOException | RuntimeException e) {
                android.util.Log.w("AlpineTerm","Could not refresh Android file picker",e);
            }
        }
    }

    static void mkdirs(File dir) throws IOException {
        if (!dir.exists() && !dir.mkdirs() && !dir.isDirectory())
            throw new IOException("Cannot create " + dir);
    }

    private static String readText(File file) {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                new FileInputStream(file), StandardCharsets.UTF_8))) {
            return r.readLine();
        } catch (IOException e) {
            return null;
        }
    }

    private static void writeText(File file, String text) throws IOException {
        try (OutputStream out = new FileOutputStream(file)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static void deleteTree(File file) {
        if (!file.exists() && !Files.isSymbolicLink(file.toPath())) return;
        if (Files.isSymbolicLink(file.toPath()) || !file.isDirectory()) {
            file.delete();
            return;
        }
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        file.delete();
    }

    private static void extractTarGz(InputStream raw, File rootfs) throws IOException {
        try (GZIPInputStream gz = new GZIPInputStream(raw, 65536)) {
            byte[] header = new byte[512];
            byte[] buffer = new byte[32768];
            while (true) {
                int got = readFully(gz, header);
                if (got == 0) break;
                if (got != 512) throw new IOException("Truncated tar header");
                if (isZeroBlock(header)) break;

                String name = field(header, 0, 100);
                String prefix = field(header, 345, 155);
                if (!prefix.isEmpty()) name = prefix + "/" + name;
                long mode = parseOctal(header, 100, 8);
                long size = parseOctal(header, 124, 12);
                char type = (char) (header[156] & 0xff);
                String link = field(header, 157, 100);
                if (type == 0) type = '0';

                File target = resolve(rootfs, name);
                boolean skipData = false;

                if (type == '5') {
                    mkdirs(target);
                    applyMode(target, mode);
                } else if (type == '0') {
                    File parent = target.getParentFile();
                    if (parent != null) mkdirs(parent);
                    try (OutputStream out = new FileOutputStream(target)) {
                        long left = size;
                        while (left > 0) {
                            int want = (int) Math.min(buffer.length, left);
                            int n = gz.read(buffer, 0, want);
                            if (n < 0) throw new IOException("Truncated tar entry " + name);
                            out.write(buffer, 0, n);
                            left -= n;
                        }
                    }
                    applyMode(target, mode);
                    skipData = true;
                } else if (type == '2') {
                    File parent = target.getParentFile();
                    if (parent != null) mkdirs(parent);
                    if (target.exists() || Files.isSymbolicLink(target.toPath())) target.delete();
                    try {
                        Files.createSymbolicLink(target.toPath(), Paths.get(link));
                    } catch (UnsupportedOperationException | FileAlreadyExistsException e) {
                        throw new IOException("Cannot create symlink " + name, e);
                    }
                } else if (type == '1') {
                    File parent = target.getParentFile();
                    if (parent != null) mkdirs(parent);
                    File source = resolve(rootfs, link);
                    if (target.exists() || Files.isSymbolicLink(target.toPath())) target.delete();
                    try {
                        Files.createLink(target.toPath(), source.toPath());
                    } catch (IOException | UnsupportedOperationException e) {
                        try (InputStream in = new FileInputStream(source);
                             OutputStream out = new FileOutputStream(target)) {
                            byte[] copy = new byte[16384];
                            int n;
                            while ((n = in.read(copy)) > 0) out.write(copy, 0, n);
                        }
                    }
                } else if (type == 'x' || type == 'g' || type == 'L' || type == 'K') {
                    // Metadata-only records; the bundled tarball does not rely on them.
                } else {
                    // Unknown entry type: skip its payload.
                }

                if (!skipData) {
                    long left = size;
                    while (left > 0) {
                        int want = (int) Math.min(buffer.length, left);
                        int n = gz.read(buffer, 0, want);
                        if (n < 0) throw new IOException("Truncated tar data " + name);
                        left -= n;
                    }
                }
                long pad = (512 - (size % 512)) % 512;
                while (pad > 0) {
                    int want = (int) Math.min(buffer.length, pad);
                    int n = gz.read(buffer, 0, want);
                    if (n < 0) throw new IOException("Truncated tar padding");
                    pad -= n;
                }
            }
        }
    }

    private static void applyMode(File file, long mode) {
        boolean executable = (mode & 0111) != 0;
        file.setExecutable(executable, false);
        file.setReadable(true, false);
        file.setWritable((mode & 0200) != 0 || file.isDirectory(), true);
    }

    private static File resolve(File root, String rawName) throws IOException {
        String name = rawName;
        while (name.startsWith("./")) name = name.substring(2);
        while (name.startsWith("/")) name = name.substring(1);
        if (name.isEmpty() || name.equals(".")) return root;
        File target = root;
        for (String part : name.split("/")) {
            if (part.isEmpty() || part.equals(".")) continue;
            if (part.equals("..")) throw new IOException("Unsafe tar path: " + rawName);
            target = new File(target, part);
        }
        String rootPath = root.getCanonicalPath();
        String targetPath = target.getCanonicalPath();
        if (!targetPath.equals(rootPath) && !targetPath.startsWith(rootPath + File.separator))
            throw new IOException("Tar path escapes rootfs: " + rawName);
        return target;
    }

    private static String field(byte[] h, int offset, int length) {
        int end = offset;
        while (end < offset + length && h[end] != 0) end++;
        return new String(h, offset, end - offset, StandardCharsets.UTF_8);
    }

    private static long parseOctal(byte[] h, int offset, int length) {
        long value = 0;
        int end = offset + length;
        int i = offset;
        while (i < end && (h[i] == ' ' || h[i] == 0)) i++;
        for (; i < end && h[i] >= '0' && h[i] <= '7'; i++) {
            value = (value << 3) + (h[i] - '0');
        }
        return value;
    }

    private static int readFully(InputStream in, byte[] buffer) throws IOException {
        int total = 0;
        while (total < buffer.length) {
            int n = in.read(buffer, total, buffer.length - total);
            if (n < 0) break;
            total += n;
        }
        return total;
    }

    private static boolean isZeroBlock(byte[] h) {
        for (byte b : h) if (b != 0) return false;
        return true;
    }
}
