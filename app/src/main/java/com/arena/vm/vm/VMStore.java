package com.arena.vm.vm;

import android.content.Context;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * Persists VM definitions as one JSON file in the app's private files dir.
 * VM disks and ISO copies live under filesDir/vms/<id>.
 */
public class VMStore {
    private static final String TAG = "VMStore";
    private static final String FILE = "vms.json";

    private final File storeFile;
    private List<VM> vms = new ArrayList<>();

    public VMStore(Context ctx) {
        storeFile = new File(ctx.getFilesDir(), FILE);
        load();
    }

    public List<VM> list() {
        return Collections.unmodifiableList(vms);
    }

    public VM byId(String id) {
        for (VM v : vms) if (v.id.equals(id)) return v;
        return null;
    }

    public synchronized VM create(String name, int ramMb, int cores, int diskGb,
                                  String isoSourceFile) {
        String id = UUID.randomUUID().toString().substring(0, 8);
        String isoName = isoSourceFile != null
                ? new File(isoSourceFile).getName()
                : "";
        VM vm = new VM(id, name, ramMb, cores, diskGb, isoSourceFile, isoName, false);
        vms.add(vm);
        save();
        return vm;
    }

    public synchronized void remove(VM vm) {
        vms.remove(vm);
        save();
    }

    private void load() {
        try {
            if (!storeFile.exists()) return;
            String s = readAll(storeFile);
            JSONObject root = new JSONObject(s);
            JSONArray arr = root.getJSONArray("vms");
            List<VM> loaded = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                loaded.add(VM.fromJson(arr.getJSONObject(i)));
            }
            vms = loaded;
        } catch (Exception e) {
            Log.w(TAG, "failed to load store", e);
            vms = new ArrayList<>();
        }
    }

    private void save() {
        try {
            JSONArray arr = new JSONArray();
            for (VM v : vms) arr.put(v.toJson());
            JSONObject root = new JSONObject();
            root.put("vms", arr);
            storeFile.getParentFile().mkdirs();
            FileOutputStream fos = new FileOutputStream(storeFile);
            fos.write(root.toString(2).getBytes("UTF-8"));
            fos.flush();
            fos.close();
        } catch (Exception e) {
            Log.w(TAG, "failed to save store", e);
        }
    }

    private static String readAll(File f) throws Exception {
        InputStream in = new FileInputStream(f);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        in.close();
        return out.toString("UTF-8");
    }

    /** Directory holding a given VM's disk + iso copy. */
    public static File vmDir(Context ctx, VM vm) {
        File d = new File(ctx.getFilesDir(), "vms/" + vm.id);
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public static File diskFile(Context ctx, VM vm) {
        return new File(vmDir(ctx, vm), "disk.img");
    }

    public static File isoFile(Context ctx, VM vm) {
        return new File(vmDir(ctx, vm), "boot.iso");
    }
}
