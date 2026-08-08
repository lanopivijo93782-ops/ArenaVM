package com.arena.vm.ui;

import android.content.Context;
import android.content.Intent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.RecyclerView;

import com.arena.vm.R;
import com.arena.vm.vm.VM;
import com.arena.vm.vm.VMStore;

import java.util.List;

public class VMAdapter extends RecyclerView.Adapter<VMAdapter.VH> {

    public interface Host {
        void onChanged();
    }

    private final Context ctx;
    private final List<VM> vms;
    private final VMStore store;
    private final Host host;

    public VMAdapter(Context ctx, List<VM> vms, VMStore store, Host host) {
        this.ctx = ctx;
        this.vms = vms;
        this.store = store;
        this.host = host;
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(ctx).inflate(R.layout.item_vm, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH h, int pos) {
        VM vm = vms.get(pos);
        h.name.setText(vm.name);
        h.meta.setText(vm.ramMb + " MB · " + vm.cores + " CPU · "
                + vm.diskGb + " ГБ" + (vm.isoFileName.isEmpty() ? "" : "\n" + vm.isoFileName));
        h.status.setText(R.string.stopped);

        h.start.setOnClickListener(v -> {
            Intent i = new Intent(ctx, ConsoleActivity.class);
            i.putExtra("vmId", vm.id);
            ctx.startActivity(i);
        });

        h.itemView.setOnLongClickListener(v -> {
            new AlertDialog.Builder(ctx)
                    .setMessage(ctx.getString(R.string.delete_confirm, vm.name))
                    .setPositiveButton(R.string.delete, (d, w) -> {
                        store.remove(vm);
                        host.onChanged();
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
            return true;
        });
    }

    @Override
    public int getItemCount() {
        return vms.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        TextView name, meta, status;
        Button start;

        VH(View v) {
            super(v);
            name = v.findViewById(R.id.vmName);
            meta = v.findViewById(R.id.vmMeta);
            status = v.findViewById(R.id.vmStatus);
            start = v.findViewById(R.id.startBtn);
        }
    }
}
