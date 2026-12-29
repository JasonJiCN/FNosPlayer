package com.feiniu.player;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

public class LibraryAdapter extends RecyclerView.Adapter<LibraryAdapter.VH> {
    public interface OnItemClick {
        void onClick(Library library);
    }

    private final List<Library> items = new ArrayList<>();
    private final ApiClient api;
    private final OnItemClick listener;

    public LibraryAdapter(ApiClient api, OnItemClick listener) {
        this.api = api;
        this.listener = listener;
    }

    public void setItems(List<Library> libraries) {
        items.clear();
        items.addAll(libraries);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_library, parent, false);
        return new VH(view);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        Library library = items.get(position);
        holder.tvTitle.setText(library.title);
        holder.tvCategory.setText(library.categoryLabel());
        PosterLoader.load(holder.ivPoster, api.imageUrl(library.poster, 300), api.getToken());
        holder.itemView.setOnClickListener(v -> listener.onClick(library));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        final ImageView ivPoster;
        final TextView tvTitle;
        final TextView tvCategory;

        VH(@NonNull View itemView) {
            super(itemView);
            ivPoster = itemView.findViewById(R.id.ivPoster);
            tvTitle = itemView.findViewById(R.id.tvTitle);
            tvCategory = itemView.findViewById(R.id.tvCategory);
        }
    }
}
