package com.feiniu.player;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * "My favorites" backed by the logged-in NAS account. The list is fetched from
 * /v/api/v1/favorite/list every time the screen resumes, and removals call the server first.
 */
public class FavoritesActivity extends AppCompatActivity {
    private RecyclerView rvFavorites;
    private TextView tvEmpty;
    private TextView tvCount;
    private TextView tvError;
    private ProgressBar progressFavorites;
    private View errorBox;
    private ImageButton btnRefresh;
    private ImageButton btnRetry;
    private FavoriteAdapter adapter;
    private ApiClient api;
    private ExecutorService executor;

    private final List<FavoriteItem> favoriteItems = new ArrayList<>();
    private boolean loading;
    private boolean removing;
    private int requestSeq;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!SessionManager.isLoggedIn(this)) {
            SessionManager.expire(this, "请先登录");
            return;
        }
        setContentView(R.layout.activity_favorites);

        rvFavorites = findViewById(R.id.rvFavorites);
        tvEmpty = findViewById(R.id.tvEmpty);
        tvCount = findViewById(R.id.tvCount);
        tvError = findViewById(R.id.tvError);
        progressFavorites = findViewById(R.id.progressFavorites);
        errorBox = findViewById(R.id.errorBox);
        btnRetry = findViewById(R.id.btnRetry);
        btnRefresh = findViewById(R.id.btnRefresh);
        ImageButton btnBack = findViewById(R.id.btnBack);

        api = SessionManager.api(this);
        executor = Executors.newSingleThreadExecutor();

        btnBack.setOnClickListener(v -> finish());
        btnRefresh.setOnClickListener(v -> loadFavorites());
        btnRetry.setOnClickListener(v -> loadFavorites());

        adapter = new FavoriteAdapter(api, new FavoriteAdapter.Listener() {
            @Override
            public void onOpen(FavoriteItem item) {
                ArrayList<PlayQueueItem> queue = new ArrayList<>();
                int index = -1;
                for (FavoriteItem favorite : favoriteItems) {
                    if (favorite.guid.equals(item.guid)) {
                        index = queue.size();
                    }
                    queue.add(new PlayQueueItem(favorite.guid, favorite.title,
                            favorite.type, favorite.poster));
                }
                if (index < 0) {
                    queue.clear();
                    queue.add(new PlayQueueItem(item.guid, item.title, item.type, item.poster));
                    index = 0;
                }
                startActivity(PlayerActivity.createQueueIntent(FavoritesActivity.this, queue, index));
            }

            @Override
            public void onRemove(FavoriteItem item) {
                confirmRemoveFavorite(item);
            }
        });
        rvFavorites.setLayoutManager(new LinearLayoutManager(this));
        rvFavorites.setAdapter(adapter);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (SessionManager.isLoggedIn(this)) {
            adapter.notifyDataSetChanged();
            loadFavorites();
        }
    }

    private void loadFavorites() {
        if (loading) {
            return;
        }
        loading = true;
        errorBox.setVisibility(View.GONE);
        if (adapter.getItemCount() == 0) {
            progressFavorites.setVisibility(View.VISIBLE);
            rvFavorites.setVisibility(View.GONE);
            tvEmpty.setVisibility(View.GONE);
        }
        final int seq = ++requestSeq;
        executor.execute(() -> {
            try {
                List<FavoriteItem> items = api.getFavorites();
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || seq != requestSeq) {
                        return;
                    }
                    loading = false;
                    progressFavorites.setVisibility(View.GONE);
                    errorBox.setVisibility(View.GONE);
                    showItems(items);
                });
            } catch (ApiException e) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || seq != requestSeq) {
                        return;
                    }
                    loading = false;
                    if (e.isSessionExpired()) {
                        SessionManager.expire(FavoritesActivity.this, "登录已失效，请重新登录");
                        return;
                    }
                    progressFavorites.setVisibility(View.GONE);
                    if (adapter.getItemCount() == 0) {
                        rvFavorites.setVisibility(View.GONE);
                        tvEmpty.setVisibility(View.GONE);
                        tvError.setText(e.getMessage());
                        errorBox.setVisibility(View.VISIBLE);
                    } else {
                        Toast.makeText(FavoritesActivity.this, e.getMessage(), Toast.LENGTH_SHORT).show();
                    }
                });
            }
        });
    }

    /** Requires explicit confirmation before removing a favorite from the account. */
    private void confirmRemoveFavorite(FavoriteItem item) {
        if (removing || isFinishing() || isDestroyed()) {
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle("取消收藏")
                .setMessage("确定取消收藏「" + item.title + "」吗？")
                .setNegativeButton("取消", null)
                .setPositiveButton("确定", (dialog, which) -> removeFavorite(item))
                .show();
    }

    private void removeFavorite(FavoriteItem item) {
        if (removing) {
            return;
        }
        removing = true;
        executor.execute(() -> {
            try {
                api.removeFavorite(item.guid);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    removing = false;
                    Toast.makeText(FavoritesActivity.this, "已取消收藏并同步到飞牛账号", Toast.LENGTH_SHORT).show();
                    loadFavorites();
                });
            } catch (ApiException e) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    removing = false;
                    if (e.isSessionExpired()) {
                        SessionManager.expire(FavoritesActivity.this, "登录已失效，请重新登录");
                        return;
                    }
                    Toast.makeText(FavoritesActivity.this, "取消收藏失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
                    // Re-read the server state so the list never drifts from the account.
                    loadFavorites();
                });
            }
        });
    }

    private void showItems(List<FavoriteItem> items) {
        favoriteItems.clear();
        favoriteItems.addAll(items);
        adapter.setItems(items);
        if (items.isEmpty()) {
            tvEmpty.setVisibility(View.VISIBLE);
            rvFavorites.setVisibility(View.GONE);
            tvCount.setText("飞牛账号收藏");
        } else {
            tvEmpty.setVisibility(View.GONE);
            rvFavorites.setVisibility(View.VISIBLE);
            tvCount.setText("共 " + items.size() + " 个收藏 · 与飞牛账号同步");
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
