package com.arena.vm.vm;

import org.json.JSONObject;

/**
 * Immutable-ish model of a virtual machine configuration.
 * All paths are private-app paths (filesDir), ISO path is a copy of the user's
 * picked ISO (app-private copy), so the VM can boot it without SAF permission.
 */
public class VM {
    public final String id;          // stable unique id (file name)
    public final String name;        // display name
    public final int ramMb;          // guest RAM
    public final int cores;          // guest SMP
    public final int diskGb;         // raw disk size
    public final String isoPath;     // app-private copy of ISO
    public final String isoFileName;
    public final boolean hasGpu;     // keep future-proof; currently software vga

    public VM(String id, String name, int ramMb, int cores, int diskGb,
              String isoPath, String isoFileName, boolean hasGpu) {
        this.id = id;
        this.name = name;
        this.ramMb = ramMb;
        this.cores = cores;
        this.diskGb = diskGb;
        this.isoPath = isoPath;
        this.isoFileName = isoFileName;
        this.hasGpu = hasGpu;
    }

    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("id", id);
            o.put("name", name);
            o.put("ramMb", ramMb);
            o.put("cores", cores);
            o.put("diskGb", diskGb);
            o.put("isoPath", isoPath);
            o.put("isoFileName", isoFileName);
            o.put("hasGpu", hasGpu);
        } catch (Exception ignored) { }
        return o;
    }

    public static VM fromJson(JSONObject o) {
        return new VM(
                o.optString("id"),
                o.optString("name", "VM"),
                o.optInt("ramMb", 1024),
                o.optInt("cores", 2),
                o.optInt("diskGb", 8),
                o.optString("isoPath", ""),
                o.optString("isoFileName", ""),
                o.optBoolean("hasGpu", false)
        );
    }
}
