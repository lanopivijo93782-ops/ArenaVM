package com.arena.vm.ui;

import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.arena.vm.R;
import com.arena.vm.qemu.QemuLauncher;
import com.arena.vm.vm.VM;
import com.arena.vm.vm.VMStore;
import com.arena.vm.vnc.VncClient;
import com.arena.vm.vnc.VncView;

public class ConsoleActivity extends AppCompatActivity {

    private final Handler ui = new Handler(Looper.getMainLooper());

    private VM vm;
    private QemuLauncher qemu;
    private VncClient vnc;
    private VncView vncView;
    private TextView statusText;

    private boolean ctrlHeld, altHeld, shiftHeld;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_console);

        statusText = findViewById(R.id.statusText);
        vncView = findViewById(R.id.vncView);
        vncView.setPointerSender(new VncView.PointerSender() {
            @Override public void sendPointer(int x, int y, int mask) { if (vnc != null) vnc.pointer(x, y, mask); }
            @Override public void sendTap(int x, int y) {
                if (vnc != null) { vnc.pointer(x, y, 1); vnc.pointer(x, y, 0); }
            }
        });

        buildKeypad();

        String vmId = getIntent().getStringExtra("vmId");
        VMStore store = new VMStore(this);
        vm = store.byId(vmId);
        if (vm == null) { finish(); return; }

        qemu = new QemuLauncher(this);

        findViewById(R.id.stopBtn).setOnClickListener(v -> stopAll());

        startVm();
    }

    private void startVm() {
        statusText.setText(R.string.connect_vnc);
        final int display = Math.abs(vm.id.hashCode()) % 100;
        new Thread(() -> {
            try {
                qemu.start(vm, display);
            } catch (Exception e) {
                ui.post(() -> {
                    statusText.setText("Ошибка запуска: " + e.getMessage());
                    Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show();
                });
                return;
            }
            int port = qemu.getVncPort();
            if (port < 0) { ui.post(() -> statusText.setText("Нет VNC-порта")); return; }
            connectVnc("127.0.0.1", port);
        }, "qemu-start").start();
    }

    private void connectVnc(String host, int port) {
        vnc = new VncClient(host, port, "", new VncClient.Listener() {
            @Override public void onConnected(int w, int h) {
                ui.post(() -> {
                    statusText.setText("ВМ работает · " + w + "×" + h);
                    vncView.setBitmap(vnc.getBitmap());
                });
            }
            @Override public void onFramebuffer() {
                Bitmap b = vnc.getBitmap();
                if (b != null) ui.post(() -> vncView.setBitmap(b));
            }
            @Override public void onError(String message) {
                ui.post(() -> statusText.setText("VNC: " + message));
            }
            @Override public void onDisconnected() {
                ui.post(() -> statusText.setText("Соединение закрыто"));
            }
        });
        vnc.start();
    }

    // ---- on-screen keyboard -------------------------------------------

    private void buildKeypad() {
        LinearLayout row = findViewById(R.id.keyRow);
        addKey(row, "Esc", 0xff1b, false);
        addKey(row, "Tab", 0xff09, false);
        addKey(row, "↵", 0xff0d, false);
        addKey(row, "⌫", 0xff08, false);
        addKey(row, "Del", 0xffff, false);
        addKey(row, "↑", 0xff52, false);
        addKey(row, "↓", 0xff54, false);
        addKey(row, "←", 0xff51, false);
        addKey(row, "→", 0xff53, false);
        addKey(row, "Space", 0x0020, false);
        addKey(row, "Ctrl", 0xffe3, true);
        addKey(row, "Alt", 0xffe9, true);
        addKey(row, "Shift", 0xffe1, true);
    }

    private void addKey(LinearLayout row, String label, final int keysym, final boolean toggle) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(12);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(4, 4, 4, 4);
        b.setLayoutParams(lp);

        b.setOnClickListener(v -> {
            if (toggle) {
                if (keysym == 0xffe3) ctrlHeld = !ctrlHeld;
                else if (keysym == 0xffe9) altHeld = !altHeld;
                else shiftHeld = !shiftHeld;
                b.setSelected(ctrlHeld && keysym == 0xffe3
                        || altHeld && keysym == 0xffe9
                        || shiftHeld && keysym == 0xffe1);
                sendModifiers();
            } else {
                if (vnc != null) { vnc.key(keysym, true); vnc.key(keysym, false); }
            }
        });
        row.addView(b);
    }

    private void sendModifiers() {
        if (vnc == null) return;
        vnc.key(0xffe3, ctrlHeld);
        vnc.key(0xffe9, altHeld);
        vnc.key(0xffe1, shiftHeld);
    }

    private void stopAll() {
        if (vnc != null) { vnc.stop(); vnc = null; }
        if (qemu != null) qemu.stop();
        statusText.setText(R.string.stopped);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        stopAll();
    }
}
