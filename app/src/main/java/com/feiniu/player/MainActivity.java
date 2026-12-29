package com.feiniu.player;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {
    private RecyclerView rvLibraries;
    private LibraryAdapter adapter;
    private ProgressBar progressMain;
    private View errorBox;
    private TextView tvError;
    private TextView tvEmpty;
    private TextView tvAccount;
    private ImageButton btnRetry;
    private ImageButton btnLogout;
    private ImageButton btnRefresh;
    private View btnFavorites;
    private TextView tvFavoriteCount;

    private final List<Library> libraries = new ArrayList<>();
    private ExecutorService executor;
    private ApiClient api;
    private boolean loading;
    private boolean loadedOnce;
    private int favoriteCount = -1;
    private boolean favoriteCountLoading;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!SessionManager.isLoggedIn(this)) {
            openLogin(null);
            return;
        }
        setContentView(R.layout.activity_main);
        executor = Executors.newSingleThreadExecutor();
        api = SessionManager.api(this);

        rvLibraries = findViewById(R.id.rvLibraries);
        progressMain = findViewById(R.id.progressMain);
        errorBox = findViewById(R.id.errorBox);
        tvError = findViewById(R.id.tvError);
        tvEmpty = findViewById(R.id.tvEmpty);
        tvAccount = findViewById(R.id.tvAccount);
        btnRetry = findViewById(R.id.btnRetry);
        btnLogout = findViewById(R.id.btnLogout);
        btnRefresh = findViewById(R.id.btnRefresh);
        btnFavorites = findViewById(R.id.btnFavorites);
        tvFavoriteCount = findViewById(R.id.tvFavoriteCount);

        adapter = new LibraryAdapter(api, this::openLibrary);
        rvLibraries.setLayoutManager(new LinearLayoutManager(this));
        rvLibraries.setAdapter(adapter);

        btnRetry.setOnClickListener(v -> loadLibraries());
        btnRefresh.setOnClickListener(v -> loadLibraries());
        btnLogout.setOnClickListener(v -> logout());
        btnFavorites.setOnClickListener(v -> startActivity(new Intent(this, FavoritesActivity.class)));
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!SessionManager.isLoggedIn(this)) {
            return;
        }
        updateAccountLine();
        updateFavoritesButton();
        if (!loadedOnce && !loading) {
            loadLibraries();
        } else if (loadedOnce && !favoriteCountLoading) {
            // Favorites may have changed on the player / favorites screen or another client.
            refreshFavoriteCount();
        }
    }

    private void updateAccountLine() {
        String server = SessionManager.getServer(this);
        String authority;
        try {
            authority = Uri.parse(server).getAuthority();
        } catch (Exception e) {
            authority = server;
        }
        if (authority == null || authority.isEmpty()) {
            authority = server;
        }
        tvAccount.setText("已登录：" + SessionManager.getUsername(this) + " · " + authority);
    }

    private void updateFavoritesButton() {
        tvFavoriteCount.setText(favoriteCount >= 0 ? String.valueOf(favoriteCount) : "…");
        btnFavorites.setContentDescription(favoriteCount >= 0
                ? "我的收藏，共 " + favoriteCount + " 项" : "我的收藏");
    }

    private void loadLibraries() {
        if (loading) {
            return;
        }
        loading = true;
        errorBox.setVisibility(View.GONE);
        tvEmpty.setVisibility(View.GONE);
        if (libraries.isEmpty()) {
            progressMain.setVisibility(View.VISIBLE);
            rvLibraries.setVisibility(View.GONE);
        }
        final ApiClient requestApi = api;
        executor.execute(() -> {
            try {
                // One-time upgrade path: move favorites saved locally by 1.0.0 to the NAS account.
                FavoriteStore.migrateLegacyToServer(MainActivity.this, requestApi);
                List<Library> result = requestApi.getLibraries();
                int count = -1;
                try {
                    count = requestApi.getFavorites().size();
                } catch (ApiException favoriteError) {
                    if (favoriteError.isSessionExpired()) {
                        throw favoriteError;
                    }
                }
                final int resolvedCount = count;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    loading = false;
                    loadedOnce = true;
                    if (resolvedCount >= 0) {
                        favoriteCount = resolvedCount;
                        updateFavoritesButton();
                    }
                    libraries.clear();
                    libraries.addAll(result);
                    adapter.setItems(libraries);
                    progressMain.setVisibility(View.GONE);
                    if (libraries.isEmpty()) {
                        tvEmpty.setVisibility(View.VISIBLE);
                        rvLibraries.setVisibility(View.GONE);
                    } else {
                        tvEmpty.setVisibility(View.GONE);
                        rvLibraries.setVisibility(View.VISIBLE);
                    }
                });
            } catch (ApiException e) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    if (e.isSessionExpired()) {
                        SessionManager.expire(MainActivity.this, "登录已失效，请重新登录");
                        return;
                    }
                    loading = false;
                    progressMain.setVisibility(View.GONE);
                    if (libraries.isEmpty()) {
                        tvError.setText(e.getMessage());
                        errorBox.setVisibility(View.VISIBLE);
                        rvLibraries.setVisibility(View.GONE);
                    } else {
                        tvError.setText(e.getMessage());
                        errorBox.setVisibility(View.VISIBLE);
                    }
                });
            }
        });
    }

    private void refreshFavoriteCount() {
        if (favoriteCountLoading) {
            return;
        }
        favoriteCountLoading = true;
        final ApiClient requestApi = api;
        executor.execute(() -> {
            try {
                int count = requestApi.getFavorites().size();
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    favoriteCountLoading = false;
                    favoriteCount = count;
                    updateFavoritesButton();
                });
            } catch (ApiException e) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    favoriteCountLoading = false;
                    if (e.isSessionExpired()) {
                        SessionManager.expire(MainActivity.this, "登录已失效，请重新登录");
                    }
                });
            }
        });
    }

    private void openLibrary(Library library) {
        Intent intent = new Intent(this, BrowseActivity.class);
        intent.putExtra(BrowseActivity.EXTRA_ANCESTOR_GUID, library.guid);
        intent.putExtra(BrowseActivity.EXTRA_TITLE, library.title);
        startActivity(intent);
    }

    private void logout() {
        SessionManager.clearToken(this);
        openLogin(null);
    }

    private void openLogin(String message) {
        Intent intent = new Intent(this, LoginActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        if (message != null) {
            intent.putExtra(LoginActivity.EXTRA_MESSAGE, message);
        }
        startActivity(intent);
        finish();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (executor != null) {
            executor.shutdownNow();
        }
    }
}
