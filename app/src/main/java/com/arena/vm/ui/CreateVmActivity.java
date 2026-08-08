package com.arena.vm.ui;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.widget.Button;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.arena.vm.R;
import com.arena.vm.vm.VM;
import com.arena.vm.vm.VMStore;

import java.io.InputStream;
import java.io.OutputStream;

/**
 * Form to create a new VM: name, ISO (via Storage Access Framework), RAM,
 * CPU cores and disk size. On create the ISO is copied into the app's private
 * storage so the VM can boot it without ongoing permissions.
 */
public class CreateVmActivity extends AppCompatActivity {

    private static final int REQ_ISO = 1001;

    private final Handler ui = new Handler(Looper.getMainLooper());

    private TextView nameInput, isoLabel, ramVal, coreVal, diskVal;
    private SeekBar ramSeek, coreSeek, diskSeek;
    private Uri isoUri;
    private String isoDisplayName;
    private boolean busy;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_create_vm);

        nameInput = findViewById(R.id.nameInput);
        isoLabel = findViewById(R.id.isoLabel);
        ramSeek = findViewById(R.id.ramSeek);
        coreSeek = findViewById(R.id.coreSeek);
        diskSeek = findViewById(R.id.diskSeek);
        ramVal = findViewById(R.id.ramVal);
        coreVal = findViewById(R.id.coreVal);
        diskVal = findViewById(R.id.diskVal);

        ramSeek.setMax(48); // 512 MB .. 8192 MB step 128? -> represent in 128MB units
        ramSeek.setProgress(8); // 1024 MB
        coreSeek.setMax(7);
        coreSeek.setProgress(1); // 2 cores
        diskSeek.setMax(31);
        diskSeek.setProgress(7); // 8 GB

        refreshLabels();

        ramSeek.setOnSeekBarChangeListener(simple(() -> refreshLabels()));
        coreSeek.setOnSeekBarChangeListener(simple(() -> refreshLabels()));
        diskSeek.setOnSeekBarChangeListener(simple(() -> refreshLabels()));

        findViewById(R.id.pickIsoBtn).setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("application/octet-stream");
            i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/x-iso9660-image", "application/octet-stream"});
            startActivityForResult(i, REQ_ISO);
        });

        findViewById(R.id.createBtn).setOnClickListener(v -> create(false));
        findViewById(R.id.createBootBtn).setOnClickListener(v -> create(true));
    }

    private SeekBar.OnSeekBarChangeListener simple(Runnable r) {
        return new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean u) { if (u) r.run(); }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        };
    }

    private void refreshLabels() {
        ramVal.setText(ramMb() + " МБ");
        coreVal.setText(cores() + " CPU");
        diskVal.setText(diskGb() + " ГБ");
    }

    private int ramMb() { return (ramSeek.getProgress() + 1) * 128; } // 128..6272
    private int cores() { return coreSeek.getProgress() + 1; }        // 1..8
    private int diskGb() { return diskSeek.getProgress() + 1; }       // 1..32

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_ISO && resultCode == RESULT_OK && data != null && data.getData() != null) {
            isoUri = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(isoUri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) { }
            isoDisplayName = queryName(isoUri);
            isoLabel.setText(getString(R.string.iso_selected) + ": " + isoDisplayName);
        }
    }

    private String queryName(Uri uri) {
        try (android.database.Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) return c.getString(idx);
            }
        } catch (Exception ignored) { }
        return uri.getLastPathSegment();
    }

    private void create(final boolean boot) {
        if (busy) return;
        String name = nameInput.getText().toString().trim();
        if (name.isEmpty()) {
            Toast.makeText(this, "Укажите имя ВМ", Toast.LENGTH_SHORT).show();
            return;
        }
        if (isoUri == null) {
            Toast.makeText(this, "Выберите ISO-образ", Toast.LENGTH_SHORT).show();
            return;
        }

        busy = true;
        final VMStore store = new VMStore(this);
        final VM vm = store.create(name, ramMb(), cores(), diskGb(), isoDisplayName);

        new Thread(() -> {
            try {
                copyIso(vm);
            } catch (Exception e) {
                ui.post(() -> Toast.makeText(this, "Ошибка копирования ISO: " + e.getMessage(),
                        Toast.LENGTH_LONG).show());
            }
            ui.post(() -> {
                busy = false;
                if (boot) {
                    Intent i = new Intent(this, ConsoleActivity.class);
                    i.putExtra("vmId", vm.id);
                    startActivity(i);
                }
                finish();
            });
        }, "iso-copy").start();
    }

    private void copyIso(VM vm) throws Exception {
        java.io.File iso = VMStore.isoFile(this, vm);
        iso.getParentFile().mkdirs();
        try (InputStream in = getContentResolver().openInputStream(isoUri);
             OutputStream out = new java.io.FileOutputStream(iso)) {
            if (in == null) throw new IllegalStateException("Cannot open ISO");
            byte[] buf = new byte[1 << 18];
            int n;
            long total = 0;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
                total += n;
            }
            out.flush();
        }
    }
}
