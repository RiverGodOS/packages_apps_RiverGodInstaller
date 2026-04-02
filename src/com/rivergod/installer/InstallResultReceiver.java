/*
 * RiverGod OS - Install Result Receiver
 * Получает результат установки от PackageInstaller и показывает его пользователю
 */
package com.rivergod.installer;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.widget.Toast;

public class InstallResultReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS,
                PackageInstaller.STATUS_FAILURE);
        String packageName = intent.getStringExtra(PackageInstaller.EXTRA_PACKAGE_NAME);

        switch (status) {
            case PackageInstaller.STATUS_SUCCESS:
                Toast.makeText(context,
                    "✓ Приложение установлено" + (packageName != null ? ": " + packageName : ""),
                    Toast.LENGTH_LONG).show();
                break;

            case PackageInstaller.STATUS_PENDING_USER_ACTION:
                // Нужно подтверждение пользователя
                Intent confirmIntent = intent.getParcelableExtra(Intent.EXTRA_INTENT);
                if (confirmIntent != null) {
                    confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    context.startActivity(confirmIntent);
                }
                break;

            case PackageInstaller.STATUS_FAILURE_ABORTED:
                Toast.makeText(context, "Установка отменена", Toast.LENGTH_SHORT).show();
                break;

            case PackageInstaller.STATUS_FAILURE_BLOCKED:
                Toast.makeText(context,
                    "✗ Установка заблокирована. Разреши установку из неизвестных источников.",
                    Toast.LENGTH_LONG).show();
                break;

            case PackageInstaller.STATUS_FAILURE_CONFLICT:
                Toast.makeText(context,
                    "✗ Конфликт: уже установлена другая версия с другой подписью.",
                    Toast.LENGTH_LONG).show();
                break;

            case PackageInstaller.STATUS_FAILURE_INCOMPATIBLE:
                Toast.makeText(context,
                    "✗ Несовместимо с этим устройством или версией Android.",
                    Toast.LENGTH_LONG).show();
                break;

            case PackageInstaller.STATUS_FAILURE_INVALID:
                Toast.makeText(context,
                    "✗ Неверный APK файл. Повреждён или несовместим.",
                    Toast.LENGTH_LONG).show();
                break;

            case PackageInstaller.STATUS_FAILURE_STORAGE:
                Toast.makeText(context,
                    "✗ Недостаточно места для установки.",
                    Toast.LENGTH_LONG).show();
                break;

            default:
                String msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                Toast.makeText(context,
                    "✗ Ошибка установки: " + (msg != null ? msg : "код " + status),
                    Toast.LENGTH_LONG).show();
                break;
        }
    }
}
