package com.feiniu.player;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Tiny authenticated image loader. The NAS serves posters only when the Authorization header is
 * present, so a generic image library without header support would not work.
 */
public final class PosterLoader {
    private static final LruCache<String, Bitmap> CACHE =
            new LruCache<String, Bitmap>(12 * 1024 * 1024) {
                @Override
                protected int sizeOf(String key, Bitmap value) {
                    return value.getByteCount();
                }
            };
    private static final ExecutorService EXECUTOR = Executors.newFixedThreadPool(4);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private PosterLoader() {
    }

    public static void load(ImageView imageView, String url, String token) {
        Object tag = url == null ? "" : url;
        imageView.setTag(R.id.tag_poster_url, tag);
        if (url == null || url.isEmpty() || token == null || token.isEmpty()) {
            imageView.setImageResource(R.drawable.poster_placeholder);
            return;
        }
        Bitmap cached = CACHE.get(url);
        if (cached != null) {
            imageView.setImageBitmap(cached);
            return;
        }
        imageView.setImageResource(R.drawable.poster_placeholder);
        final WeakReference<ImageView> reference = new WeakReference<>(imageView);
        final String requestUrl = url;
        final String authToken = token;
        EXECUTOR.execute(() -> {
            Bitmap bitmap = download(requestUrl, authToken);
            if (bitmap != null) {
                CACHE.put(requestUrl, bitmap);
            }
            MAIN.post(() -> {
                ImageView view = reference.get();
                if (view == null) {
                    return;
                }
                Object currentTag = view.getTag(R.id.tag_poster_url);
                if (!requestUrl.equals(currentTag)) {
                    return;
                }
                if (bitmap != null) {
                    view.setImageBitmap(bitmap);
                } else {
                    view.setImageResource(R.drawable.poster_placeholder);
                }
            });
        });
    }

    private static Bitmap download(String url, String token) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(20000);
            connection.setRequestProperty("Authorization", token);
            connection.setRequestProperty("Accept", "image/webp,image/*,*/*;q=0.8");
            connection.setInstanceFollowRedirects(true);
            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) {
                return null;
            }
            try (InputStream in = connection.getInputStream()) {
                return BitmapFactory.decodeStream(in);
            }
        } catch (Exception e) {
            return null;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }
}
