package com.arena.vm.qemu;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.util.Log;

import com.arena.vm.vm.VM;
import com.arena.vm.vm.VMStore;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.List;

/**
 * Launches QEMU (TCG, software emulation) as a child process for a given VM.
 *
 * The QEMU executables are expected to be shipped as app assets under
 * assets/qemu/<abi>/qemu-system-<target> (plus any libs they need). On first
 * use they are copied to the app's private files dir and made executable, then
 * launched with ProcessBuilder. The guest display is exposed over a VNC server
 * bound to 127.0.0.1 so the built-in VNC client can render it on screen.
 *
 * No root / KVM is required: we use the "tcg" accelerator. On devices that
 * expose /dev/kvm to apps, -accel=kvm is not used (Android apps never get it
 * without root), so TCG is the only universal option.
 */
public final class QemuLauncher {

    private static final String TAG = "QemuLauncher";

    private final Context ctx;
    private Process process;

    public QemuLauncher(Context ctx) {
        this.ctx = ctx.getApplicationContext();
    }

    public boolean isRunning() {
        return process != null && process.isAlive();
    }

    /** @return the VNC port the running guest is exposed on, or -1. */
    public int getVncPort() {
        return vncPort;
    }

    private int vncPort = -1;

    /**
     * Copy the QEMU binary from assets into a private dir, chmod +x.
     * @return the executable File, or null if not present.
     */
    public File prepareBinary() {
        try {
            String abi = findAbi();
            if (abi == null) return null;

            File dstDir = new File(ctx.getFilesDir(), "qemu/" + abi);
            if (!dstDir.exists()) dstDir.mkdirs();

            String[] names = {"qemu-system-" + QemuConstants.TARGET_ARCH};
            // QEMU may need libs next to it; copy a known whitelist if present.
            String[] libs = {"libz.so", "libutil.so", "libgcc.so", "libstdc++.so", "libglib-2.0.so"};
            List<String> toCopy = new ArrayList<>();
            for (String n : names) toCopy.add(n);
            for (String l : libs) toCopy.add(l);

            File exe = null;
            for (String n : toCopy) {
                String assetPath = "qemu/" + abi + "/" + n;
                File out = new File(dstDir, n);
                if (!copyAsset(assetPath, out)) continue;
                if (n.equals("qemu-system-" + QemuConstants.TARGET_ARCH)) {
                    out.setExecutable(true, true);
                    exe = out;
                }
            }
            return exe;
        } catch (Exception e) {
            Log.e(TAG, "prepareBinary failed", e);
            return null;
        }
    }

    private String findAbi() {
        // Prefer native ABI(s). Works both for arm and x86 Android devices.
        for (String abi : new String[]{
                android.os.Build.SUPPORTED_ABIS != null
                        ? android.os.Build.SUPPORTED_ABIS.length > 0
                            ? android.os.Build.SUPPORTED_ABIS[0] : "x86_64"
                        : "x86_64"
        }) {
            String norm = normalizeAbi(abi);
            if (norm != null) return norm;
        }
        return null;
    }

    private String normalizeAbi(String abi) {
        if (abi == null) return null;
        if (abi.contains("arm64") || abi.equals("aarch64")) return "arm64-v8a";
        if (abi.startsWith("armeabi") || abi.contains("armv7")) return "armeabi-v7a";
        if (abi.startsWith("x86_64") || abi.contains("x86-64")) return "x86_64";
        if (abi.startsWith("x86")) return "x86_64"; // QEMU on 32-bit not shipped
        return null;
    }

    private boolean copyAsset(String assetPath, File out) {
        try {
            ApplicationInfo ai = ctx.getApplicationInfo();
            InputStream in = ctx.getAssets().open(assetPath);
            OutputStream os = new FileOutputStream(out);
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) != -1) os.write(buf, 0, n);
            os.flush();
            os.close();
            in.close();
            out.setReadable(true, false);
            return true;
        } catch (Exception e) {
            return false; // asset not present
        }
    }

    /**
     * Boot the VM.
     * @param vm the VM to run
     * @param displayNumber VNC display number (0..99) -> port 5900+n
     */
    public synchronized void start(VM vm, int displayNumber) throws Exception {
        if (isRunning()) return;

        File exe = prepareBinary();
        if (exe == null) {
            throw new IllegalStateException("QEMU binary not bundled. See scripts/build-qemu-android.sh");
        }

        File disk = VMStore.diskFile(ctx, vm);
        if (!disk.exists()) createSparseDisk(disk, vm.diskGb * 1024L * 1024L * 1024L);

        File iso = VMStore.isoFile(ctx, vm);
        if (vm.isoPath != null && !vm.isoPath.isEmpty()) {
            // Ensure the app-private ISO copy exists (created during VM creation).
        }

        int port = QemuConstants.VNC_BASE_PORT + displayNumber;
        vncPort = port;

        List<String> cmd = new ArrayList<>();
        cmd.add(exe.getAbsolutePath());
        cmd.add("-machine"); cmd.add("q35,accel=tcg,usb=off");
        cmd.add("-cpu"); cmd.add("max");
        cmd.add("-smp"); cmd.add(String.valueOf(vm.cores));
        cmd.add("-m"); cmd.add(vm.ramMb + "M");
        cmd.add("-drive"); cmd.add("file=" + disk.getAbsolutePath() + ",if=virtio,format=raw");
        if (iso.exists()) {
            cmd.add("-cdrom"); cmd.add(iso.getAbsolutePath());
            cmd.add("-boot"); cmd.add("d");
        } else {
            cmd.add("-boot"); cmd.add("c");
        }
        cmd.add("-netdev"); cmd.add("user,id=n0");
        cmd.add("-device"); cmd.add("virtio-net-pci,netdev=n0");
        cmd.add("-vga"); cmd.add("std");
        cmd.add("-display"); cmd.add("none");
        cmd.add("-vnc"); cmd.add("127.0.0.1:" + displayNumber);
        cmd.add("-rtc"); cmd.add("base=localtime");
        cmd.add("-no-shutdown");

        Log.i(TAG, "launch: " + String.join(" ", cmd));

        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.redirectErrorStream(true);
        pb.directory(exe.getParentFile());
        process = pb.start();
        // Drain stdout/stderr in the background to avoid blocking.
        drain(process);
    }

    public synchronized void stop() {
        if (process != null) {
            process.destroy();
            try { process.waitFor(3000, java.util.concurrent.TimeUnit.MILLISECONDS); }
            catch (InterruptedException ignored) { }
            if (process.isAlive()) process.destroyForcibly();
            process = null;
        }
        vncPort = -1;
    }

    private void drain(final Process p) {
        Thread t = new Thread(() -> {
            try {
                InputStream is = p.getInputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = is.read(buf)) != -1) {
                    // discard; log first chunk occasionally
                }
            } catch (Exception ignored) { }
        });
        t.setDaemon(true);
        t.start();
    }

    /** Create a sparse raw disk of the requested size. */
    private static void createSparseDisk(File f, long size) throws Exception {
        RandomAccessFile raf = new RandomAccessFile(f, "rw");
        raf.setLength(size);
        raf.close();
    }
}
