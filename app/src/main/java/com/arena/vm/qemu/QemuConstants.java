package com.arena.vm.qemu;

/**
 * Central place for QEMU related constants and device/arch mapping.
 */
public final class QemuConstants {

    /** ABI tag -> asset directory name under assets/qemu/<abi>/ */
    public static final String[] SUPPORTED_ABIS = {
            "arm64-v8a", "armeabi-v7a", "x86_64"
    };

    /** x86_64 guest is the primary supported target for full-distro ISO boot. */
    public static final String TARGET_ARCH = "x86_64";

    /** Base VNC port. VNC listens on 127.0.0.1:(BASE + displayNumber). */
    public static final int VNC_BASE_PORT = 5900;

    private QemuConstants() {}
}
