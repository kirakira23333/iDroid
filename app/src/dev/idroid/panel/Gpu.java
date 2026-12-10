// SPDX-License-Identifier: GPL-3.0-or-later

package dev.idroid.panel;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.util.Log;
import android.view.Display;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Hardware rendering (gpu/README.md): the GPU's host, a process of this app beside iOS's.
 * The package carries it as three native libraries, the one place an app may execute a
 * file from: libgpuhost.so (gpu-host), libreims_vgpu.so (the library it holds the device
 * of) and libreims_vgpu_compile.so (the library's shader compile helper). iOS's side, the
 * Metal bundle, is among the package's assets and goes into the root at every boot, so
 * the two ends are always of one build.
 */
final class Gpu {
    private static final String TAG = "iDroid";
    /** The host's socket, in the abstract namespace: this app's processes alone may connect. */
    private static final String SOCKET = "@dev.idroid.panel.gpu";
    private static final String BUNDLE = "assets/gpu/reims-graphics.bundle/";
    static final String[] PROGRAMS = {"libgpuhost.so", "libreims_vgpu_compile.so", "libidroidrelay.so"};

    private Gpu() { }

    /**
     * Starts the host and returns ikernel's options for a boot that draws with it; none
     * where there is no host to start (a package built without it, a file `no-gpu` beside
     * the root, a GPU the library does not take): iOS then draws on the CPU.
     */
    static List<String> start(Context c, File home) {
        String libs = c.getApplicationInfo().nativeLibraryDir;
        File host = new File(libs, "libgpuhost.so");
        if (!host.exists() || new File(home, "no-gpu").exists()) return Collections.emptyList();
        File dir = new File(home, "gpu"), log = new File(home, "gpu-host.log");
        try {
            installBundle(c, new File(home, "root/System/Library/Extensions/reims-graphics.bundle"));
            // The frames go to this app's window through the relay the package carries for a
            // host of another user (the development boot's): for this one it only connects.
            // For debugging, a file gpu-host.args beside the root, one argument a line: the
            // host's options in place of -v (--trace: a line for each command buffer).
            List<String> cmd = new ArrayList<>();
            cmd.add(host.getPath());
            List<String> flags = Kernel.lines(new File(home, "gpu-host.args"));
            if (flags.isEmpty()) cmd.add("-v"); else cmd.addAll(flags);
            Collections.addAll(cmd, "--display", libs + "/libidroidrelay.so", SOCKET);
            if (launch(c, cmd, dir, log, false).accelerated) return options(c);
            Log.w(TAG, "the GPU's host did not start (files/gpu-host.log): drawing on the CPU");
        } catch (IOException | InterruptedException e) {
            Log.w(TAG, "no GPU's host: drawing on the CPU", e);
        }
        return Collections.emptyList();
    }

    enum Probe {
        SYSTEM(R.string.gpu_ok, true), TURNIP(R.string.gpu_turnip, true),
        NO_HOST(R.string.gpu_no_host, false), REFUSED(R.string.gpu_refused, false);

        final int message;
        final boolean accelerated;

        Probe(int message, boolean accelerated) {
            this.message = message;
            this.accelerated = accelerated;
        }
    }

    /**
     * Can this device's GPU draw for iOS? The host is started as a boot starts it (without
     * the display, on a socket of its own) and asked nothing: it listens once the library
     * has taken the device. A few seconds; not on the main thread.
     */
    static Probe probe(Context c) {
        File host = new File(c.getApplicationInfo().nativeLibraryDir, "libgpuhost.so");
        if (!host.exists()) return Probe.NO_HOST;
        File dir = new File(Kernel.home(c), "gpu"), log = new File(Kernel.home(c), "gpu-probe.log");
        try {
            return launch(c, java.util.Arrays.asList(host.getPath(), "-v", SOCKET + "-probe"), dir, log, true);
        } catch (IOException | InterruptedException e) {
            Log.w(TAG, "the GPU's host did not start", e);
            return Probe.REFUSED;
        }
    }

    private static Probe launch(Context c, List<String> cmd, File dir, File log, boolean probe)
            throws IOException, InterruptedException {
        File tmp = new File(dir, "tmp");
        tmp.mkdirs();
        ProcessBuilder b = new ProcessBuilder(cmd).directory(dir).redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.appendTo(log));
        b.environment().put("HOME", dir.getPath());
        b.environment().put("TMPDIR", tmp.getPath());
        if (attempt(b, log, probe, false)) return Probe.SYSTEM;

        File libs = new File(c.getApplicationInfo().nativeLibraryDir);
        if (!new File("/dev/kgsl-3d0").exists() || !new File(libs, "libidroid_turnip.so").isFile())
            return Probe.REFUSED;
        File links = turnipDirectory(c, libs);
        String inherited = b.environment().get("LD_LIBRARY_PATH");
        b.environment().put("LD_LIBRARY_PATH", links + ":" + libs + (inherited == null ? "" : ":" + inherited));
        b.environment().put("IDROID_TURNIP_DIR", links.getPath());
        b.environment().put("IDROID_TURNIP_LIBDIR", libs.getPath());
        return attempt(b, log, probe, true) ? Probe.TURNIP : Probe.REFUSED;
    }

    // metal2vulkan tries libvulkan.so.1 first. Android's own libraries need the
    // complete system libvulkan.so when the graphics host starts.
    private static synchronized File turnipDirectory(Context c, File libs) throws IOException {
        String install = new File(c.getApplicationInfo().sourceDir).getParentFile().getName();
        Path dir = new File(c.getCodeCacheDir(), "turnip-" + install).toPath();
        Files.createDirectories(dir);
        Files.deleteIfExists(dir.resolve("libvulkan.so"));
        Path link = dir.resolve("libvulkan.so.1");
        if (!Files.exists(link))
            Files.createSymbolicLink(link, new File(libs, "libidroid_turnip_loader.so").toPath());
        return dir.toFile();
    }

    private static boolean attempt(ProcessBuilder b, File log, boolean probe, boolean turnip)
            throws IOException, InterruptedException {
        try (OutputStream out = new FileOutputStream(log, turnip)) {
            out.write((turnip ? "\n[Turnip]\n" : "[System Vulkan]\n").getBytes(StandardCharsets.UTF_8));
        }
        long from = log.length();
        Process p = b.start();
        boolean ready = false;
        try {
            for (int i = 0; i < 150 && p.isAlive(); i++) {
                String output = outputSince(log, from);
                if (output.contains("listening on") && (!turnip || output.contains("iDroid Turnip active:"))) {
                    ready = true;
                    return true;
                }
                Thread.sleep(100);
            }
            return false;
        } finally {
            if (probe || !ready) {
                p.destroyForcibly();
                p.waitFor();
            }
        }
    }

    /** What scripts/boot-gpu.sh gives ikernel, and why, is said there. */
    private static List<String> options(Context c) {
        List<String> o = new ArrayList<>();
        Collections.addAll(o, "--gpu", SOCKET, "--gpu-not", "cameracaptured",
                "--guest-env", "CA_DISABLE_PRECOMPILED_PIPELINES=1",
                "--guest-env", "CA_DISABLE_COMPRESSED_CG_IMAGES=1",
                "--guest-env", "RB_DISABLE_GPU=1",
                "--guest-env", "CA_DISABLE_COMPUTE_BLUR=1",
                "--guest-env", "CA_DISABLE_BACKDROP_COMPUTE=1");
        // iOS draws as often as this screen refreshes at its fastest.
        float fastest = 0;
        Display d = c.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        if (d != null) for (Display.Mode m : d.getSupportedModes()) fastest = Math.max(fastest, m.getRefreshRate());
        if (Math.round(fastest) > 60) Collections.addAll(o, "--refresh", String.valueOf(Math.round(fastest)));
        return o;
    }

    /** The bundle's files out of the package into `to`, where they differ. */
    private static void installBundle(Context c, File to) throws IOException {
        try (ZipFile apk = new ZipFile(c.getApplicationInfo().sourceDir)) {
            for (Enumeration<? extends ZipEntry> all = apk.entries(); all.hasMoreElements(); ) {
                ZipEntry e = all.nextElement();
                if (e.isDirectory() || !e.getName().startsWith(BUNDLE)) continue;
                File f = new File(to, e.getName().substring(BUNDLE.length()));
                if (!f.getCanonicalPath().startsWith(to.getCanonicalPath() + File.separator)) continue;
                f.getParentFile().mkdirs();
                try (InputStream in = apk.getInputStream(e)) {
                    byte[] bytes = readAll(in);
                    if (f.exists() && f.length() == bytes.length && java.util.Arrays.equals(bytes, readAll(f))) continue;
                    // A new file, not the old one written over: a process that has it mapped keeps its own.
                    File fresh = new File(f.getPath() + ".new");
                    try (OutputStream out = new FileOutputStream(fresh)) {
                        out.write(bytes);
                    }
                    if (!fresh.renameTo(f)) throw new IOException("cannot put " + f + " in place");
                }
            }
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream all = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[65536];
        for (int n; (n = in.read(buf)) > 0; ) all.write(buf, 0, n);
        return all.toByteArray();
    }

    private static byte[] readAll(File f) throws IOException {
        try (InputStream in = new java.io.FileInputStream(f)) {
            return readAll(in);
        }
    }

    private static String outputSince(File log, long from) {
        try (RandomAccessFile r = new RandomAccessFile(log, "r")) {
            r.seek(from);
            byte[] b = new byte[(int) Math.min(r.length() - from, 65536)];
            r.readFully(b);
            return new String(b, StandardCharsets.ISO_8859_1);
        } catch (IOException e) {
            return "";
        }
    }
}
