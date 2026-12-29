package com.feiniu.player;

import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class LoginActivity extends AppCompatActivity {
    public static final String EXTRA_MESSAGE = "extra_message";

    private EditText etServer;
    private EditText etUsername;
    private EditText etPassword;
    private CheckBox cbRemember;
    private ImageButton btnClearPassword;
    private TextView tvError;
    private ImageButton btnLogin;
    private ProgressBar progressLogin;
    private ExecutorService executor;
    private boolean loading;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_login);
        executor = Executors.newSingleThreadExecutor();

        etServer = findViewById(R.id.etServer);
        etUsername = findViewById(R.id.etUsername);
        etPassword = findViewById(R.id.etPassword);
        cbRemember = findViewById(R.id.cbRemember);
        btnClearPassword = findViewById(R.id.btnClearPassword);
        tvError = findViewById(R.id.tvError);
        btnLogin = findViewById(R.id.btnLogin);
        progressLogin = findViewById(R.id.progressLogin);

        etServer.setText(SessionManager.getServer(this));
        etUsername.setText(SessionManager.getUsername(this));

        String message = getIntent().getStringExtra(EXTRA_MESSAGE);
        if (SessionManager.isLoggedIn(this) && TextUtils.isEmpty(message)) {
            openMain();
            return;
        }
        if (!TextUtils.isEmpty(message)) {
            showError(message);
        }

        loadRememberedPassword();
        btnLogin.setOnClickListener(v -> attemptLogin());
        etPassword.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                attemptLogin();
                return true;
            }
            return false;
        });
        btnClearPassword.setOnClickListener(v -> clearSavedPassword());
        cbRemember.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (!isChecked) {
                CredentialStore.clear(this);
                updateClearPasswordButton();
            }
        });
    }

    private void loadRememberedPassword() {
        if (CredentialStore.isRemembered(this)) {
            String saved = CredentialStore.loadPassword(this);
            if (!saved.isEmpty()) {
                cbRemember.setChecked(true);
                etPassword.setText(saved);
                etPassword.setSelection(saved.length());
            }
        }
        updateClearPasswordButton();
    }

    private void updateClearPasswordButton() {
        btnClearPassword.setVisibility(CredentialStore.isRemembered(this) ? View.VISIBLE : View.GONE);
    }

    private void clearSavedPassword() {
        CredentialStore.clear(this);
        if (cbRemember.isChecked()) {
            cbRemember.setChecked(false);
        }
        etPassword.setText("");
        updateClearPasswordButton();
        Toast.makeText(this, "已清除保存的密码", Toast.LENGTH_SHORT).show();
    }

    private void attemptLogin() {
        if (loading) {
            return;
        }
        String serverInput = etServer.getText().toString().trim();
        String username = etUsername.getText().toString().trim();
        String password = etPassword.getText().toString();

        if (serverInput.isEmpty()) {
            showError("请输入服务器地址");
            return;
        }
        final String server = ApiClient.normalizeServer(serverInput);
        if (!ApiClient.isValidServer(server)) {
            showError("服务器地址格式不正确，例如：https://nas.example.com:5667");
            return;
        }
        if (username.isEmpty()) {
            showError("请输入用户名");
            return;
        }
        if (password.isEmpty()) {
            showError("请输入密码");
            return;
        }

        final boolean rememberRequested = cbRemember.isChecked();
        hideKeyboard();
        setLoading(true);
        tvError.setVisibility(View.GONE);
        executor.execute(() -> {
            try {
                ApiClient api = new ApiClient(server, null);
                String token = api.login(username, password);
                SessionManager.saveLogin(LoginActivity.this, server, username, token);
                boolean rememberFailed = false;
                if (rememberRequested) {
                    // Encrypted with an Android Keystore key; plaintext never touches disk or logs.
                    rememberFailed = !CredentialStore.savePassword(LoginActivity.this, password);
                } else {
                    CredentialStore.clear(LoginActivity.this);
                }
                final boolean showRememberError = rememberFailed;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    setLoading(false);
                    if (showRememberError) {
                        Toast.makeText(LoginActivity.this,
                                "登录成功，但密码保存失败（系统安全存储不可用）", Toast.LENGTH_LONG).show();
                    }
                    openMain();
                });
            } catch (ApiException e) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    setLoading(false);
                    showError(loginErrorMessage(e));
                });
            }
        });
    }

    private String loginErrorMessage(ApiException e) {
        if (e.isPasswordIncorrect()) {
            return "用户名或密码错误，请检查后重试";
        }
        if (e.isSessionExpired()) {
            return "登录失败，请稍后重试";
        }
        if (e.isNetworkError()) {
            return e.getMessage();
        }
        return "登录失败：" + e.getMessage();
    }

    private void setLoading(boolean value) {
        loading = value;
        btnLogin.setEnabled(!value);
        btnLogin.setAlpha(value ? 0.5f : 1f);
        btnLogin.setContentDescription(value ? "登录中" : "登录");
        progressLogin.setVisibility(value ? View.VISIBLE : View.GONE);
        etServer.setEnabled(!value);
        etUsername.setEnabled(!value);
        etPassword.setEnabled(!value);
        cbRemember.setEnabled(!value);
        btnClearPassword.setEnabled(!value);
    }

    private void showError(String message) {
        tvError.setText(message);
        tvError.setVisibility(View.VISIBLE);
    }

    private void hideKeyboard() {
        View focus = getCurrentFocus();
        if (focus != null) {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.hideSoftInputFromWindow(focus.getWindowToken(), 0);
            }
        }
    }

    private void openMain() {
        startActivity(new Intent(this, MainActivity.class));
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
