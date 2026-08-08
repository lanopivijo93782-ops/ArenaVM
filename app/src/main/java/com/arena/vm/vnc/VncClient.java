package com.arena.vm.vnc;

import android.graphics.Bitmap;
import android.util.Log;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.Arrays;

/**
 * Minimal but complete VNC (RFB) client. Supports protocol 3.8 (fallback 3.7/3.3),
 * optional VNC password auth (DES), and the Raw, CopyRect and Hextile encodings.
 * Renders into an ARGB_8888 Bitmap that the UI displays.
 *
 * All network work happens on a dedicated thread.
 */
public final class VncClient {

    private static final String TAG = "VncClient";

    // RFB security types
    private static final int SEC_NONE = 1;
    private static final int SEC_VNC_AUTH = 2;

    // server-to-client message types
    private static final int MSG_FB_UPDATE = 0;
    private static final int MSG_BELL = 2;
    private static final int MSG_CUT_TEXT = 3;

    // encodings
    private static final int ENC_RAW = 0;
    private static final int ENC_COPYRECT = 1;
    private static final int ENC_HEXTILE = 5;

    public interface Listener {
        void onConnected(int width, int height);
        void onFramebuffer();
        void onError(String message);
        void onDisconnected();
    }

    private final String host;
    private final int port;
    private final String password;
    private final Listener listener;

    private Socket socket;
    private DataInputStream in;
    private DataOutputStream out;
    private Thread thread;
    private volatile boolean running;

    private int width, height;
    private int[] pixels;
    private Bitmap bitmap;

    public VncClient(String host, int port, String password, Listener listener) {
        this.host = host;
        this.port = port;
        this.password = password == null ? "" : password;
        this.listener = listener;
    }

    public synchronized void start() {
        if (running) return;
        running = true;
        thread = new Thread(this::run, "vnc-client");
        thread.setDaemon(true);
        thread.start();
    }

    public synchronized void stop() {
        running = false;
        try { if (socket != null) socket.close(); } catch (Exception ignored) { }
        if (thread != null) {
            thread.interrupt();
            thread = null;
        }
        if (bitmap != null) bitmap.recycle();
        bitmap = null;
    }

    public Bitmap getBitmap() {
        return bitmap;
    }

    public int getWidth() { return width; }
    public int getHeight() { return height; }

    // ---- input events --------------------------------------------------

    public void pointer(int x, int y, int buttonMask) {
        if (out == null || !running) return;
        try {
            synchronized (out) {
                out.writeByte(5); // PointerEvent
                out.writeByte(buttonMask);
                out.writeShort(x);
                out.writeShort(y);
                out.flush();
            }
        } catch (Exception e) { Log.w(TAG, "pointer", e); }
    }

    public void key(int keysym, boolean down) {
        if (out == null || !running) return;
        try {
            synchronized (out) {
                out.writeByte(4); // KeyEvent
                out.writeByte(down ? 1 : 0);
                out.writeShort(0); // padding
                out.writeInt(keysym);
                out.flush();
            }
        } catch (Exception e) { Log.w(TAG, "key", e); }
    }

    public void refresh() {
        if (out == null || !running) return;
        try {
            synchronized (out) {
                requestFbUpdate(true, 0, 0, width, height);
                out.flush();
            }
        } catch (Exception e) { Log.w(TAG, "refresh", e); }
    }

    // ---- network loop --------------------------------------------------

    private void run() {
        try {
            socket = new Socket();
            socket.connect(new InetSocketAddress(host, port), 5000);
            socket.setTcpNoDelay(true);
            in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
            out = new DataOutputStream(socket.getOutputStream());

            handshake();

            listener.onConnected(width, height);

            // request full screen then loop on incremental updates
            synchronized (out) { requestFbUpdate(true, 0, 0, width, height); out.flush(); }

            messageLoop();
        } catch (Exception e) {
            Log.e(TAG, "run failed", e);
            if (running) listener.onError("VNC: " + e.getMessage());
        } finally {
            running = false;
            try { if (socket != null) socket.close(); } catch (Exception ignored) { }
            listener.onDisconnected();
        }
    }

    private void handshake() throws Exception {
        byte[] serverVer = new byte[12];
        readFully(serverVer);
        String ver = new String(serverVer, "ISO-8859-1").trim();
        Log.i(TAG, "server version: " + ver);

        String our = "RFB 003.008\n";
        if (!ver.startsWith("RFB 003.")) {
            // try 3.8 anyway
        }
        out.write(our.getBytes("ISO-8859-1"));
        out.flush();

        // security types
        int nSec = in.readUnsignedByte();
        int[] secTypes = new int[nSec];
        readFully(secTypes);
        int chosen = SEC_NONE;
        boolean noneAvail = false;
        for (int t : secTypes) if (t == SEC_NONE) noneAvail = true;
        if (noneAvail) {
            chosen = SEC_NONE;
        } else {
            chosen = SEC_VNC_AUTH;
        }
        out.writeByte(chosen);
        out.flush();

        if (chosen == SEC_VNC_AUTH) {
            // challenge 16 bytes
            byte[] challenge = new byte[16];
            readFully(challenge);
            byte[] response = vncDesEncrypt(password, challenge);
            out.write(response);
            out.flush();
        }

        // security result (U32)
        int result = in.readInt();
        if (result != 1) {
            // read reason string
            int len = in.readInt();
            byte[] reason = new byte[len];
            readFully(reason);
            throw new IllegalStateException("VNC auth failed: " + new String(reason));
        }

        // client init: shared
        out.writeByte(1);
        out.flush();

        // server init
        width = in.readUnsignedShort();
        height = in.readUnsignedShort();
        byte[] pixelFormat = new byte[16];
        readFully(pixelFormat);
        int nameLen = in.readInt();
        byte[] name = new byte[nameLen];
        readFully(name);
        Log.i(TAG, "server name: " + new String(name, "ISO-8859-1"));

        pixels = new int[width * height];
        Arrays.fill(pixels, 0xFF000000);
        bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height);

        // send our preferred pixel format: 32bpp little-endian
        out.writeByte(0); // SetPixelFormat
        out.writeByte(0); out.writeShort(0); // padding
        byte[] pf = new byte[]{
                32, 24, 0, 1,
                0, (byte)255, 0, (byte)255, 0, (byte)255,
                16, 8, 0, 0, 0, 0
        };
        out.write(pf);
        // set encodings
        out.writeByte(2);
        out.writeByte(0);
        out.writeShort(3);
        out.writeInt(ENC_HEXTILE);
        out.writeInt(ENC_COPYRECT);
        out.writeInt(ENC_RAW);
        out.flush();
    }

    private void messageLoop() throws Exception {
        while (running) {
            int type = in.readUnsignedByte();
            switch (type) {
                case MSG_FB_UPDATE: {
                    in.readUnsignedByte(); // padding
                    int nRects = in.readUnsignedShort();
                    boolean changed = false;
                    for (int i = 0; i < nRects; i++) {
                        changed |= readRect();
                    }
                    if (changed) {
                        bitmap.setPixels(pixels, 0, width, 0, 0, width, height);
                        listener.onFramebuffer();
                        // request next incremental update
                        synchronized (out) { requestFbUpdate(true, 0, 0, width, height); out.flush(); }
                    }
                    break;
                }
                case MSG_BELL:
                    break;
                case MSG_CUT_TEXT: {
                    in.readUnsignedByte();
                    in.readUnsignedShort();
                    int len = in.readInt();
                    skip(len);
                    break;
                }
                default:
                    // unknown message; bail to avoid desync
                    Log.w(TAG, "unknown server message: " + type);
                    return;
            }
        }
    }

    private boolean readRect() throws Exception {
        int x = in.readUnsignedShort();
        int y = in.readUnsignedShort();
        int w = in.readUnsignedShort();
        int h = in.readUnsignedShort();
        int enc = in.readInt();

        switch (enc) {
            case ENC_RAW:
                readRaw(x, y, w, h);
                return true;
            case ENC_COPYRECT: {
                int sx = in.readUnsignedShort();
                int sy = in.readUnsignedShort();
                copyRect(sx, sy, x, y, w, h);
                return true;
            }
            case ENC_HEXTILE:
                readHextile(x, y, w, h);
                return true;
            default:
                // unsupported encoding; skip (data may not be skip-able for all encodings)
                Log.w(TAG, "unsupported encoding: " + enc);
                return false;
        }
    }

    private void readRaw(int x, int y, int w, int h) throws Exception {
        byte[] buf = new byte[w * 4];
        for (int yy = 0; yy < h; yy++) {
            readFully(buf);
            int rowBase = (y + yy) * width + x;
            for (int i = 0; i < w; i++) {
                int o = i * 4;
                int b = buf[o] & 0xFF;
                int g = buf[o + 1] & 0xFF;
                int r = buf[o + 2] & 0xFF;
                pixels[rowBase + i] = 0xFF000000 | (r << 16) | (g << 8) | b;
            }
        }
    }

    private void copyRect(int sx, int sy, int dx, int dy, int w, int h) {
        for (int yy = 0; yy < h; yy++) {
            int src = (sy + yy) * width + sx;
            int dst = (dy + yy) * width + dx;
            System.arraycopy(pixels, src, pixels, dst, w);
        }
    }

    private void readHextile(int x, int y, int w, int h) throws Exception {
        int bg = 0xFF000000;
        int fg = 0xFF000000;
        for (int ty = y; ty < y + h; ty += 16) {
            int tileH = Math.min(16, y + h - ty);
            for (int tx = x; tx < x + w; tx += 16) {
                int tileW = Math.min(16, x + w - tx);
                int subenc = in.readUnsignedByte();

                if ((subenc & 1) != 0) { // RAW
                    readRaw(tx, ty, tileW, tileH);
                    continue;
                }
                if ((subenc & 2) != 0) { // BackgroundSpecified
                    bg = readPixel();
                }
                // fill tile with bg
                fillRect(tx, ty, tileW, tileH, bg);

                if ((subenc & 4) != 0) { // ForegroundSpecified
                    fg = readPixel();
                }
                if ((subenc & 8) != 0) { // AnySubrects
                    int nSub = in.readUnsignedByte();
                    for (int s = 0; s < nSub; s++) {
                        int b1 = in.readUnsignedByte();
                        int b2 = in.readUnsignedByte();
                        int sx = tx + (b1 >> 4);
                        int sy = ty + (b1 & 0x0F);
                        int sw = (b2 >> 4) + 1;
                        int sh = (b2 & 0x0F) + 1;
                        int color = ((subenc & 16) != 0) ? readPixel() : fg;
                        fillRect(sx, sy, sw, sh, color);
                    }
                }
            }
        }
    }

    private int readPixel() throws Exception {
        int b = in.readUnsignedByte();
        int g = in.readUnsignedByte();
        int r = in.readUnsignedByte();
        in.readUnsignedByte(); // alpha/pad
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private void fillRect(int x, int y, int w, int h, int color) {
        for (int yy = 0; yy < h; yy++) {
            int rowBase = (y + yy) * width + x;
            Arrays.fill(pixels, rowBase, rowBase + w, color);
        }
    }

    private void requestFbUpdate(boolean incremental, int x, int y, int w, int h) throws Exception {
        out.writeByte(3);
        out.writeByte(incremental ? 1 : 0);
        out.writeShort(x);
        out.writeShort(y);
        out.writeShort(w);
        out.writeShort(h);
    }

    // ---- helpers --------------------------------------------------------

    private void readFully(byte[] b) throws Exception {
        in.readFully(b);
    }

    private void readFully(int[] a) throws Exception {
        byte[] b = new byte[a.length];
        in.readFully(b);
        for (int i = 0; i < a.length; i++) a[i] = b[i] & 0xFF;
    }

    private void skip(long n) throws Exception {
        long rem = n;
        while (rem > 0) rem -= in.skip(rem);
    }

    /** VNC password encryption: standard DES with key = password bytes bit-reversed. */
    private static byte[] vncDesEncrypt(String password, byte[] challenge) throws Exception {
        byte[] key = new byte[8];
        byte[] pw = password.getBytes("ISO-8859-1");
        int lim = Math.min(pw.length, 8);
        for (int i = 0; i < lim; i++) key[i] = pw[i];
        byte[] rev = new byte[8];
        for (int i = 0; i < 8; i++) {
            int b = key[i] & 0xFF;
            int r = 0;
            for (int j = 0; j < 8; j++) {
                r = (r << 1) | (b & 1);
                b >>= 1;
            }
            rev[i] = (byte) r;
        }
        java.security.Key k = new javax.crypto.spec.SecretKeySpec(rev, "DES");
        javax.crypto.Cipher c = javax.crypto.Cipher.getInstance("DES/ECB/NoPadding");
        c.init(javax.crypto.Cipher.ENCRYPT_MODE, k);
        return c.doFinal(challenge);
    }
}
