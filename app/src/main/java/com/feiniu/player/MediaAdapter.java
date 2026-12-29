package com.feiniu.player;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Adapter for directory contents, with a footer row used for pagination. */
public class MediaAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
    public interface Listener {
        void onItemClick(MediaItem item);

        void onLoadMore();
    }

    private static final int TYPE_ITEM = 0;
    private static final int TYPE_FOOTER = 1;

    private final List<MediaItem> items = new ArrayList<>();
    private final ApiClient api;
    private final Listener listener;
    private boolean hasMore;
    private boolean loadingMore;
    private Set<String> favoriteGuids = Collections.emptySet();

    public MediaAdapter(ApiClient api, Listener listener) {
        this.api = api;
        this.listener = listener;
    }

    public void setItems(List<MediaItem> newItems, boolean hasMore) {
        items.clear();
        items.addAll(newItems);
        this.hasMore = hasMore;
        this.loadingMore = false;
        notifyDataSetChanged();
    }

    public void appendItems(List<MediaItem> moreItems, boolean hasMore) {
        boolean hadFooter = this.hasMore;
        int oldCount = items.size();
        items.addAll(moreItems);
        int newCount = items.size();
        this.hasMore = hasMore;
        this.loadingMore = false;
        if (newCount > oldCount) {
            notifyItemRangeInserted(oldCount, newCount - oldCount);
        }
        if (!hadFooter && hasMore) {
            notifyItemInserted(newCount);
        } else if (hadFooter && !hasMore) {
            notifyItemRemoved(newCount);
        } else if (hasMore) {
            notifyItemChanged(newCount);
        }
    }

    /** Replaces the set of item guids that are currently favorited on the NAS account. */
    public void setFavoriteGuids(Set<String> guids) {
        favoriteGuids = guids == null ? Collections.emptySet() : new HashSet<>(guids);
        notifyDataSetChanged();
    }

    public void setHasMore(boolean hasMore) {
        if (this.hasMore != hasMore) {
            this.hasMore = hasMore;
            notifyItemChanged(items.size());
        }
    }

    public void setLoadingMore(boolean loading) {
        if (this.loadingMore != loading) {
            this.loadingMore = loading;
            if (hasMore) {
                notifyItemChanged(items.size());
            }
        }
    }

    public boolean hasMore() {
        return hasMore;
    }

    public int getItemCount() {
        return items.size() + (hasMore ? 1 : 0);
    }

    @Override
    public int getItemViewType(int position) {
        return position >= items.size() ? TYPE_FOOTER : TYPE_ITEM;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (viewType == TYPE_FOOTER) {
            return new FooterViewHolder(inflater.inflate(R.layout.item_footer, parent, false));
        }
        return new ItemViewHolder(inflater.inflate(R.layout.item_media, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        if (holder instanceof FooterViewHolder) {
            FooterViewHolder footer = (FooterViewHolder) holder;
            footer.progress.setVisibility(loadingMore ? View.VISIBLE : View.GONE);
            footer.tvMore.setText(loadingMore ? "正在加载…" : "加载更多");
            footer.itemView.setOnClickListener(v -> listener.onLoadMore());
            return;
        }
        ItemViewHolder vh = (ItemViewHolder) holder;
        MediaItem item = items.get(position);
        Context context = vh.itemView.getContext();
        vh.tvTitle.setText(item.title);
        String subtitle = item.typeLabel();
        if (item.durationSec > 0) {
            subtitle += " · " + formatDuration(item.durationSec);
        }
        vh.tvSubtitle.setText(subtitle);
        boolean favorite = favoriteGuids.contains(item.guid);
        vh.tvFavoriteBadge.setVisibility(favorite ? View.VISIBLE : View.GONE);
        boolean browse = isBrowseItem(item);
        boolean watched = !browse && PlaybackStore.isWatched(context, item.guid);
        vh.tvWatchedBadge.setVisibility(watched ? View.VISIBLE : View.GONE);
        if (browse) {
            vh.tvAction.setText("›");
            vh.tvAction.setTextSize(24);
            vh.tvAction.setTextColor(ContextCompat.getColor(context, R.color.text3));
        } else {
            vh.tvAction.setText("▶");
            vh.tvAction.setTextSize(15);
            vh.tvAction.setTextColor(ContextCompat.getColor(context, R.color.accent));
        }
        PosterLoader.load(vh.ivPoster, api.imageUrl(item.poster, 300), api.getToken());
        vh.itemView.setOnClickListener(v -> listener.onItemClick(item));
    }

    public static boolean isBrowseItem(MediaItem item) {
        String type = item.type == null ? "" : item.type;
        if ("Directory".equals(type) || "TV".equals(type) || "Season".equals(type)) {
            return true;
        }
        if (item.isLeafPlayable()) {
            return false;
        }
        return item.singleChildGuid != null && !item.singleChildGuid.isEmpty();
    }

    private static String formatDuration(long seconds) {
        long total = Math.max(0, seconds);
        long h = total / 3600;
        long m = (total % 3600) / 60;
        long s = total % 60;
        if (h > 0) {
            return String.format(Locale.US, "%d:%02d:%02d", h, m, s);
        }
        return String.format(Locale.US, "%d:%02d", m, s);
    }

    static class ItemViewHolder extends RecyclerView.ViewHolder {
        final ImageView ivPoster;
        final TextView tvTitle;
        final TextView tvSubtitle;
        final TextView tvFavoriteBadge;
        final TextView tvWatchedBadge;
        final TextView tvAction;

        ItemViewHolder(@NonNull View itemView) {
            super(itemView);
            ivPoster = itemView.findViewById(R.id.ivPoster);
            tvTitle = itemView.findViewById(R.id.tvTitle);
            tvSubtitle = itemView.findViewById(R.id.tvSubtitle);
            tvFavoriteBadge = itemView.findViewById(R.id.tvFavoriteBadge);
            tvWatchedBadge = itemView.findViewById(R.id.tvWatchedBadge);
            tvAction = itemView.findViewById(R.id.tvAction);
        }
    }

    static class FooterViewHolder extends RecyclerView.ViewHolder {
        final ProgressBar progress;
        final TextView tvMore;

        FooterViewHolder(@NonNull View itemView) {
            super(itemView);
            progress = itemView.findViewById(R.id.progressMore);
            tvMore = itemView.findViewById(R.id.tvMore);
        }
    }
}
