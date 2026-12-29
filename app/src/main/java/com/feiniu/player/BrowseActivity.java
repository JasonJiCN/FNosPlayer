package com.feiniu.player;

import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Directory browser. The back stack is kept in memory so drilling into a library/folder/season
 * can always return to the parent level.
 */
public class BrowseActivity extends AppCompatActivity {
    public static final String EXTRA_ANCESTOR_GUID = "ancestor_guid";
    public static final String EXTRA_PARENT_GUID = "parent_guid";
    public static final String EXTRA_TITLE = "title";

    private static final class Level {
        final String ancestorGuid;
        final String parentGuid;
        final String title;

        Level(String ancestorGuid, String parentGuid, String title) {
            this.ancestorGuid = ancestorGuid;
            this.parentGuid = parentGuid;
            this.title = title == null ? "" : title;
        }
    }

    private final List<Level> stack = new ArrayList<>();
    private final List<MediaItem> items = new ArrayList<>();
    private RecyclerView rvItems;
    private MediaAdapter adapter;
    private ProgressBar progressBrowse;
    private View errorBox;
    private TextView tvError;
    private TextView tvEmpty;
    private TextView tvTitle;
    private TextView tvBreadcrumb;
    private TextView tvCount;
    private ImageButton btnBack;
    private ImageButton btnRefresh;
    private ImageButton btnRetry;

    private ApiClient api;
    private ExecutorService executor;
    private int requestSeq = 0;
    private int currentPage = 0;
    private int totalCount = 0;
    private boolean loading;
    private boolean loadingMore;
    private boolean firstResume = true;
    private boolean favoriteGuidsLoading;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!SessionManager.isLoggedIn(this)) {
            SessionManager.expire(this, "请先登录");
            return;
        }
        setContentView(R.layout.activity_browse);

        String ancestor = getIntent().getStringExtra(EXTRA_ANCESTOR_GUID);
        String parent = getIntent().getStringExtra(EXTRA_PARENT_GUID);
        String title = getIntent().getStringExtra(EXTRA_TITLE);
        if (TextUtils.isEmpty(ancestor) && TextUtils.isEmpty(parent)) {
            finish();
            return;
        }

        executor = Executors.newSingleThreadExecutor();
        api = SessionManager.api(this);

        rvItems = findViewById(R.id.rvItems);
        progressBrowse = findViewById(R.id.progressBrowse);
        errorBox = findViewById(R.id.errorBox);
        tvError = findViewById(R.id.tvError);
        tvEmpty = findViewById(R.id.tvEmpty);
        tvTitle = findViewById(R.id.tvTitle);
        tvBreadcrumb = findViewById(R.id.tvBreadcrumb);
        tvCount = findViewById(R.id.tvCount);
        btnBack = findViewById(R.id.btnBack);
        btnRefresh = findViewById(R.id.btnRefresh);
        btnRetry = findViewById(R.id.btnRetry);

        adapter = new MediaAdapter(api, new MediaAdapter.Listener() {
            @Override
            public void onItemClick(MediaItem item) {
                handleItemClick(item);
            }

            @Override
            public void onLoadMore() {
                loadNextPage();
            }
        });
        LinearLayoutManager layoutManager = new LinearLayoutManager(this);
        rvItems.setLayoutManager(layoutManager);
        rvItems.setAdapter(adapter);
        rvItems.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                if (dy <= 0) {
                    return;
                }
                int lastVisible = layoutManager.findLastVisibleItemPosition();
                if (lastVisible >= adapter.getItemCount() - 3) {
                    loadNextPage();
                }
            }
        });

        btnBack.setOnClickListener(v -> handleBack());
        btnRefresh.setOnClickListener(v -> refreshCurrent());
        btnRetry.setOnClickListener(v -> retryCurrent());
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                handleBack();
            }
        });

        stack.add(new Level(TextUtils.isEmpty(ancestor) ? null : ancestor,
                TextUtils.isEmpty(parent) ? null : parent, title));
        loadLevel(stack.get(stack.size() - 1));
        loadFavoriteGuids();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (firstResume) {
            firstResume = false;
        } else {
            // Refresh "已收藏" markers from the server and "已播放" markers from local storage.
            adapter.notifyDataSetChanged();
            loadFavoriteGuids();
        }
    }

    /** Loads the account's favorite guids so list badges always match the NAS, not local state. */
    private void loadFavoriteGuids() {
        if (favoriteGuidsLoading || !SessionManager.isLoggedIn(this)) {
            return;
        }
        favoriteGuidsLoading = true;
        final ApiClient requestApi = api;
        executor.execute(() -> {
            try {
                List<FavoriteItem> favorites = requestApi.getFavorites();
                final Set<String> guids = new HashSet<>();
                for (FavoriteItem favorite : favorites) {
                    guids.add(favorite.guid);
                }
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    favoriteGuidsLoading = false;
                    adapter.setFavoriteGuids(guids);
                });
            } catch (ApiException e) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    favoriteGuidsLoading = false;
                    if (e.isSessionExpired()) {
                        SessionManager.expire(BrowseActivity.this, "登录已失效，请重新登录");
                    }
                });
            }
        });
    }

    private void handleItemClick(MediaItem item) {
        if (item == null) {
            return;
        }
        if (MediaAdapter.isBrowseItem(item)) {
            String nextParent = !TextUtils.isEmpty(item.singleChildGuid) ? item.singleChildGuid : item.guid;
            if (TextUtils.isEmpty(nextParent)) {
                Toast.makeText(this, "该目录暂无可浏览内容", Toast.LENGTH_SHORT).show();
                return;
            }
            Level next = new Level(null, nextParent, item.title);
            stack.add(next);
            loadLevel(next);
            return;
        }
        openPlayer(item);
    }

    private void openPlayer(MediaItem item) {
        // Build the play queue from the currently loaded playable entries of this directory.
        ArrayList<PlayQueueItem> queue = new ArrayList<>();
        int index = -1;
        for (MediaItem candidate : items) {
            if (MediaAdapter.isBrowseItem(candidate)) {
                continue;
            }
            if (candidate.guid.equals(item.guid)) {
                index = queue.size();
            }
            queue.add(new PlayQueueItem(candidate.guid, candidate.title,
                    candidate.type, candidate.poster));
        }
        if (index < 0) {
            queue.clear();
            queue.add(new PlayQueueItem(item.guid, item.title, item.type, item.poster));
            index = 0;
        }
        startActivity(PlayerActivity.createQueueIntent(this, queue, index));
    }

    private void loadNextPage() {
        if (loading || loadingMore || items.size() >= totalCount) {
            return;
        }
        fetchPage(currentPage + 1, true, stack.get(stack.size() - 1));
    }

    private void retryCurrent() {
        if (loading) {
            return;
        }
        if (items.isEmpty()) {
            loadLevel(stack.get(stack.size() - 1));
        } else {
            loadNextPage();
        }
    }

    /** Reloads the current directory from the server (refresh icon in the header). */
    private void refreshCurrent() {
        if (loading || loadingMore || stack.isEmpty()) {
            return;
        }
        loadLevel(stack.get(stack.size() - 1));
        loadFavoriteGuids();
    }

    private void loadLevel(Level level) {
        requestSeq++;
        loading = false;
        loadingMore = false;
        currentPage = 0;
        totalCount = 0;
        items.clear();
        adapter.setItems(new ArrayList<>(), false);
        errorBox.setVisibility(View.GONE);
        tvEmpty.setVisibility(View.GONE);
        progressBrowse.setVisibility(View.VISIBLE);
        rvItems.setVisibility(View.GONE);
        tvCount.setText("");
        updateHeader();
        fetchPage(1, false, level);
    }

    private void fetchPage(int page, boolean append, Level level) {
        final int seq = ++requestSeq;
        if (append) {
            loadingMore = true;
            adapter.setLoadingMore(true);
        } else {
            loading = true;
            progressBrowse.setVisibility(View.VISIBLE);
            errorBox.setVisibility(View.GONE);
            tvEmpty.setVisibility(View.GONE);
        }
        executor.execute(() -> {
            try {
                ApiClient.ItemPage result = api.getItems(level.ancestorGuid, level.parentGuid, page);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || seq != requestSeq) {
                        return;
                    }
                    loading = false;
                    loadingMore = false;
                    progressBrowse.setVisibility(View.GONE);
                    errorBox.setVisibility(View.GONE);
                    if (append) {
                        items.addAll(result.items);
                        currentPage = page;
                        totalCount = Math.max(result.total, items.size());
                        boolean hasMore = !result.items.isEmpty() && items.size() < totalCount;
                        adapter.appendItems(result.items, hasMore);
                    } else {
                        items.clear();
                        items.addAll(result.items);
                        currentPage = 1;
                        totalCount = Math.max(result.total, items.size());
                        boolean hasMore = !result.items.isEmpty() && items.size() < totalCount;
                        adapter.setItems(new ArrayList<>(items), hasMore);
                    }
                    if (items.isEmpty()) {
                        tvEmpty.setVisibility(View.VISIBLE);
                        rvItems.setVisibility(View.GONE);
                    } else {
                        tvEmpty.setVisibility(View.GONE);
                        rvItems.setVisibility(View.VISIBLE);
                    }
                    tvCount.setText(totalCount + " 项");
                });
            } catch (ApiException e) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || seq != requestSeq) {
                        return;
                    }
                    loading = false;
                    loadingMore = false;
                    if (e.isSessionExpired()) {
                        SessionManager.expire(BrowseActivity.this, "登录已失效，请重新登录");
                        return;
                    }
                    if (append) {
                        adapter.setLoadingMore(false);
                        Toast.makeText(BrowseActivity.this, e.getMessage(), Toast.LENGTH_SHORT).show();
                    } else {
                        progressBrowse.setVisibility(View.GONE);
                        rvItems.setVisibility(View.GONE);
                        tvEmpty.setVisibility(View.GONE);
                        tvError.setText(e.getMessage());
                        errorBox.setVisibility(View.VISIBLE);
                    }
                });
            }
        });
    }

    private void updateHeader() {
        Level level = stack.get(stack.size() - 1);
        tvTitle.setText(TextUtils.isEmpty(level.title) ? "浏览" : level.title);
        StringBuilder crumb = new StringBuilder();
        for (int i = 0; i < stack.size(); i++) {
            if (i > 0) {
                crumb.append(" / ");
            }
            String name = stack.get(i).title;
            crumb.append(TextUtils.isEmpty(name) ? "媒体库" : name);
        }
        tvBreadcrumb.setText(crumb.toString());
    }

    private void handleBack() {
        if (stack.size() > 1) {
            stack.remove(stack.size() - 1);
            loadLevel(stack.get(stack.size() - 1));
        } else {
            finish();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (executor != null) {
            executor.shutdownNow();
        }
    }
}
