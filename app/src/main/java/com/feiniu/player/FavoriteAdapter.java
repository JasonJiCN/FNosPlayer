package com.feiniu.player;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

public class FavoriteAdapter extends RecyclerView.Adapter<FavoriteAdapter.VH> {
    public interface Listener {
        void onOpen(FavoriteItem item);

        void onRemove(FavoriteItem item);
    }

    private final List<FavoriteItem> items = new ArrayList<>();
    private final ApiClient api;
    private final Listener listener;

    public FavoriteAdapter(ApiClient api, Listener listener) {
        this.api = api;
        this.listener = listener;
    }

    public void setItems(List<FavoriteItem> favorites) {
        items.clear();
        items.addAll(favorites);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_favorite, parent, false);
        return new VH(view);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        FavoriteItem item = items.get(position);
        holder.tvTitle.setText(item.title);
        holder.tvType.setText(item.typeLabel() + " · 飞牛账号收藏");
        holder.tvWatchedBadge.setVisibility(PlaybackStore.isWatched(
                holder.itemView.getContext(), item.guid) ? View.VISIBLE : View.GONE);
        PosterLoader.load(holder.ivPoster, api.imageUrl(item.poster, 300), api.getToken());
        holder.itemView.setOnClickListener(v -> listener.onOpen(item));
        holder.btnRemove.setOnClickListener(v -> listener.onRemove(item));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        final ImageView ivPoster;
        final TextView tvTitle;
        final TextView tvType;
        final TextView tvWatchedBadge;
        final ImageButton btnRemove;

        VH(@NonNull View itemView) {
            super(itemView);
            ivPoster = itemView.findViewById(R.id.ivPoster);
            tvTitle = itemView.findViewById(R.id.tvTitle);
            tvType = itemView.findViewById(R.id.tvType);
            tvWatchedBadge = itemView.findViewById(R.id.tvWatchedBadge);
            btnRemove = itemView.findViewById(R.id.btnRemove);
        }
    }
}
