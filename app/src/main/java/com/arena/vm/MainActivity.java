package com.arena.vm;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.arena.vm.ui.CreateVmActivity;
import com.arena.vm.ui.VMAdapter;
import com.arena.vm.vm.VMStore;

public class MainActivity extends AppCompatActivity {

    private VMStore store;
    private VMAdapter adapter;
    private TextView emptyText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        store = new VMStore(this);
        emptyText = findViewById(R.id.emptyText);
        RecyclerView list = findViewById(R.id.vmList);
        list.setLayoutManager(new LinearLayoutManager(this));

        adapter = new VMAdapter(this, store.list(), store, this::reload);
        list.setAdapter(adapter);

        findViewById(R.id.addBtn).setOnClickListener(v ->
                startActivity(new Intent(this, CreateVmActivity.class)));

        reload();
    }

    private void reload() {
        emptyText.setVisibility(store.list().isEmpty() ? View.VISIBLE : View.GONE);
        adapter.notifyDataSetChanged();
    }
}
