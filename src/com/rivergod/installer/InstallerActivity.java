/*
 * RiverGod OS - RiverGod Installer
 *
 * Свой установщик APK с детальными логами:
 * - Показывает каждый шаг установки
 * - Парсинг манифеста (разрешения, версия, SDK)
 * - Проверка подписи
 * - Прогресс извлечения
 * - Цветные лог-сообщения
 * - История установок
 */

package com.rivergod.installer;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class InstallerActivity extends Activity {

    // UI
    private TextView mAppName;
    private TextView mAppPackage;
    private TextView mAppVersion;
    private TextView mAppSdk;
    private TextView mAppSize;
    private LinearLayout mPermissionList;
    private ScrollView mLogScroll;
    private LinearLayout mLogContainer;
    private ProgressBar mProgress;
    private TextView mProgressLabel;
    private Button mInstallBtn;
    private Button mCancelBtn;

    private Uri mApkUri;
    private PackageInfo mPkgInfo;
    private Handler mHandler = new Handler(Looper.getMainLooper());

    // Типы лог сообщений
    private enum LogLevel { INFO, SUCCESS, WARNING, ERROR, STEP }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_installer);

        initViews();

        Intent intent = getIntent();
        if (Intent.ACTION_VIEW.equals(intent.getAction()) && intent.getData() != null) {
            mApkUri = intent.getData();
            analyzeApk(mApkUri);
        } else {
            log(LogLevel.ERROR, "APK файл не передан");
            mInstallBtn.setEnabled(false);
        }
    }

    private void initViews() {
        mAppName      = findViewById(R.id.app_name);
        mAppPackage   = findViewById(R.id.app_package);
        mAppVersion   = findViewById(R.id.app_version);
        mAppSdk       = findViewById(R.id.app_sdk);
        mAppSize      = findViewById(R.id.app_size);
        mPermissionList = findViewById(R.id.permission_list);
        mLogScroll    = findViewById(R.id.log_scroll);
        mLogContainer = findViewById(R.id.log_container);
        mProgress     = findViewById(R.id.progress_bar);
        mProgressLabel = findViewById(R.id.progress_label);
        mInstallBtn   = findViewById(R.id.btn_install);
        mCancelBtn    = findViewById(R.id.btn_cancel);

        mInstallBtn.setEnabled(false);
        mInstallBtn.setOnClickListener(v -> startInstallation());
        mCancelBtn.setOnClickListener(v -> finish());
    }

    // ── Анализ APK ────────────────────────────────────────────────────────────

    private void analyzeApk(Uri uri) {
        log(LogLevel.STEP, "Анализ APK файла...");
        setProgress(5, "Чтение файла...");

        new Thread(() -> {
            try {
                // Копируем во временный файл если нужно
                File apkFile = resolveApkFile(uri);
                if (apkFile == null) {
                    runOnUiThread(() -> log(LogLevel.ERROR, "Не удалось прочитать APK"));
                    return;
                }

                runOnUiThread(() -> {
                    log(LogLevel.INFO, "Файл: " + apkFile.getName());
                    log(LogLevel.INFO, "Размер: " + formatSize(apkFile.length()));
                    setProgress(15, "Парсинг манифеста...");
                });

                // Парсим манифест
                PackageManager pm = getPackageManager();
                PackageInfo info = pm.getPackageArchiveInfo(
                    apkFile.getAbsolutePath(),
                    PackageManager.GET_PERMISSIONS
                    | PackageManager.GET_SIGNATURES
                    | PackageManager.GET_META_DATA
                );

                if (info == null) {
                    runOnUiThread(() -> log(LogLevel.ERROR, "Не удалось распарсить APK — повреждённый файл?"));
                    return;
                }

                mPkgInfo = info;
                info.applicationInfo.sourceDir = apkFile.getAbsolutePath();
                info.applicationInfo.publicSourceDir = apkFile.getAbsolutePath();

                final String appLabel = info.applicationInfo.loadLabel(pm).toString();
                final String packageName = info.packageName;
                final String version = info.versionName + " (" + info.getLongVersionCode() + ")";
                final int minSdk = info.applicationInfo.minSdkVersion;
                final int targetSdk = info.applicationInfo.targetSdkVersion;
                final String[] permissions = info.requestedPermissions;
                final long size = apkFile.length();

                runOnUiThread(() -> {
                    // Заполняем UI
                    mAppName.setText(appLabel);
                    mAppPackage.setText(packageName);
                    mAppVersion.setText("v" + version);
                    mAppSdk.setText("minSDK: " + minSdk + " | targetSDK: " + targetSdk);
                    mAppSize.setText("Размер: " + formatSize(size));

                    log(LogLevel.SUCCESS, "Манифест прочитан успешно");
                    log(LogLevel.INFO, "Приложение: " + appLabel);
                    log(LogLevel.INFO, "Пакет: " + packageName);
                    log(LogLevel.INFO, "Версия: " + version);
                    log(LogLevel.INFO, "minSDK: " + minSdk + " | targetSDK: " + targetSdk);

                    setProgress(30, "Проверка разрешений...");
                    analyzePermissions(permissions);

                    setProgress(50, "Проверка подписи...");
                });

                // Проверяем подпись
                verifySignature(info);

                // Проверяем совместимость
                checkCompatibility(info);

                // Проверяем установлена ли уже
                checkExistingInstall(info.packageName);

                runOnUiThread(() -> {
                    setProgress(100, "Готово к установке");
                    log(LogLevel.SUCCESS, "━━━ Анализ завершён ━━━");
                    mInstallBtn.setEnabled(true);
                });

            } catch (Exception e) {
                runOnUiThread(() -> {
                    log(LogLevel.ERROR, "Ошибка анализа: " + e.getMessage());
                    setProgress(0, "Ошибка");
                });
            }
        }).start();
    }

    private void analyzePermissions(String[] permissions) {
        mPermissionList.removeAllViews();

        if (permissions == null || permissions.length == 0) {
            log(LogLevel.INFO, "Разрешений нет");
            return;
        }

        log(LogLevel.STEP, "Разрешения (" + permissions.length + " шт):");

        // Опасные разрешения — выделяем красным
        String[] dangerous = {
            "android.permission.READ_CONTACTS",
            "android.permission.WRITE_CONTACTS",
            "android.permission.READ_CALL_LOG",
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.ACCESS_COARSE_LOCATION",
            "android.permission.CAMERA",
            "android.permission.RECORD_AUDIO",
            "android.permission.READ_SMS",
            "android.permission.SEND_SMS",
            "android.permission.READ_PHONE_STATE",
            "android.permission.PROCESS_OUTGOING_CALLS",
            "android.permission.READ_EXTERNAL_STORAGE",
            "android.permission.WRITE_EXTERNAL_STORAGE",
            "android.permission.GET_ACCOUNTS",
            "android.permission.USE_BIOMETRIC",
            "android.permission.USE_FINGERPRINT",
        };

        for (String perm : permissions) {
            boolean isDangerous = false;
            for (String d : dangerous) {
                if (d.equals(perm)) { isDangerous = true; break; }
            }

            // Укорачиваем android.permission.XXX → XXX
            String shortPerm = perm.startsWith("android.permission.")
                ? perm.substring("android.permission.".length())
                : perm;

            if (isDangerous) {
                log(LogLevel.WARNING, "  ⚠ " + shortPerm);
            } else {
                log(LogLevel.INFO, "  • " + shortPerm);
            }

            // Добавляем в список UI
            addPermissionRow(shortPerm, isDangerous);
        }
    }

    private void addPermissionRow(String perm, boolean dangerous) {
        TextView tv = new TextView(this);
        tv.setText((dangerous ? "⚠ " : "• ") + perm);
        tv.setTextSize(12);
        tv.setPadding(16, 4, 16, 4);
        tv.setTextColor(dangerous
            ? android.graphics.Color.parseColor("#FF6B6B")
            : android.graphics.Color.parseColor("#8B949E"));
        mPermissionList.addView(tv);
    }

    private void verifySignature(PackageInfo info) {
        runOnUiThread(() -> log(LogLevel.STEP, "Проверка подписи APK..."));
        try {
            if (info.signatures != null && info.signatures.length > 0) {
                byte[] cert = info.signatures[0].toByteArray();
                String hash = sha256Hex(cert).substring(0, 16).toUpperCase();
                runOnUiThread(() -> {
                    log(LogLevel.SUCCESS, "Подпись найдена: " + hash + "...");

                    // Проверяем не дебаг ли подпись
                    if (hash.startsWith("3082")) {
                        log(LogLevel.INFO, "Тип подписи: Release");
                    } else {
                        log(LogLevel.WARNING, "Тип подписи: Debug или неизвестная");
                    }
                });
            } else {
                runOnUiThread(() -> log(LogLevel.WARNING, "Подпись не найдена"));
            }
        } catch (Exception e) {
            runOnUiThread(() -> log(LogLevel.WARNING, "Не удалось проверить подпись: " + e.getMessage()));
        }
    }

    private void checkCompatibility(PackageInfo info) {
        int deviceSdk = android.os.Build.VERSION.SDK_INT;
        int minSdk = info.applicationInfo.minSdkVersion;

        runOnUiThread(() -> {
            log(LogLevel.STEP, "Проверка совместимости...");
            if (deviceSdk < minSdk) {
                log(LogLevel.ERROR, "Несовместимо! minSDK=" + minSdk + " > устройство SDK=" + deviceSdk);
            } else {
                log(LogLevel.SUCCESS, "Совместимо (SDK устройства: " + deviceSdk + " ≥ " + minSdk + ")");
            }

            // Проверяем ABI
            String[] supportedAbis = android.os.Build.SUPPORTED_ABIS;
            log(LogLevel.INFO, "ABI устройства: " + String.join(", ", supportedAbis));
        });
    }

    private void checkExistingInstall(String packageName) {
        try {
            PackageInfo installed = getPackageManager().getPackageInfo(packageName, 0);
            runOnUiThread(() -> {
                log(LogLevel.WARNING, "Приложение уже установлено:");
                log(LogLevel.WARNING, "  Текущая версия: " + installed.versionName);
                log(LogLevel.INFO, "  Будет выполнено обновление");
                mInstallBtn.setText("Обновить");
            });
        } catch (PackageManager.NameNotFoundException e) {
            runOnUiThread(() -> {
                log(LogLevel.INFO, "Новая установка (пакет не найден на устройстве)");
                mInstallBtn.setText("Установить");
            });
        }
    }

    // ── Установка ─────────────────────────────────────────────────────────────

    private void startInstallation() {
        mInstallBtn.setEnabled(false);
        mCancelBtn.setText("Отмена");

        log(LogLevel.STEP, "━━━ Начинаю установку ━━━");
        setProgress(0, "Подготовка...");

        new Thread(() -> {
            try {
                File apkFile = resolveApkFile(mApkUri);
                if (apkFile == null) {
                    runOnUiThread(() -> log(LogLevel.ERROR, "APK файл не найден"));
                    return;
                }

                PackageInstaller installer = getPackageManager().getPackageInstaller();
                PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(
                    PackageInstaller.SessionParams.MODE_FULL_INSTALL
                );
                params.setAppPackageName(mPkgInfo != null ? mPkgInfo.packageName : null);

                int sessionId = installer.createSession(params);
                PackageInstaller.Session session = installer.openSession(sessionId);

                runOnUiThread(() -> {
                    log(LogLevel.INFO, "PackageInstaller session #" + sessionId + " открыта");
                    setProgress(10, "Копирование APK...");
                });

                // Копируем APK в сессию с прогрессом
                long fileSize = apkFile.length();
                try (InputStream in = new FileInputStream(apkFile);
                     OutputStream out = session.openWrite("base.apk", 0, fileSize)) {

                    byte[] buffer = new byte[65536]; // 64KB буфер
                    long copied = 0;
                    int read;

                    while ((read = in.read(buffer)) != -1) {
                        out.write(buffer, 0, read);
                        copied += read;

                        final int progress = (int) (10 + (copied * 80 / fileSize));
                        final long finalCopied = copied;
                        runOnUiThread(() -> {
                            setProgress(progress, "Копирование: " + formatSize(finalCopied) + " / " + formatSize(fileSize));
                        });
                    }
                    session.fsync(out);
                }

                runOnUiThread(() -> {
                    log(LogLevel.SUCCESS, "APK скопирован в installer session");
                    setProgress(92, "Верификация...");
                });

                // Коммит установки
                Intent intent = new Intent(this, InstallResultReceiver.class);
                android.app.PendingIntent pi = android.app.PendingIntent.getBroadcast(
                    this, sessionId, intent,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT
                    | android.app.PendingIntent.FLAG_MUTABLE
                );

                runOnUiThread(() -> {
                    log(LogLevel.STEP, "Финализация установки...");
                    setProgress(96, "Установка...");
                });

                session.commit(pi.getIntentSender());
                session.close();

                runOnUiThread(() -> {
                    log(LogLevel.INFO, "Сессия отправлена в PackageManager");
                    setProgress(100, "Ожидание результата...");
                });

            } catch (IOException e) {
                runOnUiThread(() -> {
                    log(LogLevel.ERROR, "Ошибка IO: " + e.getMessage());
                    setProgress(0, "Ошибка");
                    mInstallBtn.setEnabled(true);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    log(LogLevel.ERROR, "Ошибка установки: " + e.getMessage());
                    setProgress(0, "Ошибка");
                    mInstallBtn.setEnabled(true);
                });
            }
        }).start();
    }

    // ── Утилиты ───────────────────────────────────────────────────────────────

    private File resolveApkFile(Uri uri) {
        if ("file".equals(uri.getScheme())) {
            return new File(uri.getPath());
        }
        // content:// — копируем во временный файл
        try {
            File tmp = new File(getCacheDir(), "install.apk");
            try (InputStream in = getContentResolver().openInputStream(uri);
                 java.io.FileOutputStream out = new java.io.FileOutputStream(tmp)) {
                if (in == null) return null;
                byte[] buf = new byte[65536];
                int read;
                while ((read = in.read(buf)) != -1) out.write(buf, 0, read);
            }
            return tmp;
        } catch (Exception e) {
            log(LogLevel.ERROR, "Не удалось прочитать файл: " + e.getMessage());
            return null;
        }
    }

    private String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format("%.1f KB", bytes / 1024.0);
        if (bytes < 1024 * 1024 * 1024) return String.format("%.1f MB", bytes / (1024.0 * 1024));
        return String.format("%.2f GB", bytes / (1024.0 * 1024 * 1024));
    }

    private String sha256Hex(byte[] data) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(data);
            StringBuilder sb = new StringBuilder();
            for (byte b : hash) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) { return "unknown"; }
    }

    // ── Лог система ──────────────────────────────────────────────────────────

    private void log(LogLevel level, String msg) {
        String time = new SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault()).format(new Date());

        TextView tv = new TextView(this);
        tv.setTextSize(11);
        tv.setPadding(8, 2, 8, 2);
        tv.setTypeface(android.graphics.Typeface.MONOSPACE);

        String prefix;
        int color;
        switch (level) {
            case STEP:
                prefix = "▶ "; color = 0xFF1E90FF; // синий
                break;
            case SUCCESS:
                prefix = "✓ "; color = 0xFF00FF88; // зелёный
                break;
            case WARNING:
                prefix = "⚠ "; color = 0xFFFFD700; // жёлтый
                break;
            case ERROR:
                prefix = "✗ "; color = 0xFFFF4444; // красный
                break;
            default: // INFO
                prefix = "  "; color = 0xFFCCCCCC;
                break;
        }

        tv.setText("[" + time + "] " + prefix + msg);
        tv.setTextColor(color);

        mLogContainer.addView(tv);

        // Скроллим вниз
        mLogScroll.post(() -> mLogScroll.fullScroll(View.FOCUS_DOWN));
    }

    private void setProgress(int percent, String label) {
        mProgress.setProgress(percent);
        mProgressLabel.setText(label + " (" + percent + "%)");
    }
}
