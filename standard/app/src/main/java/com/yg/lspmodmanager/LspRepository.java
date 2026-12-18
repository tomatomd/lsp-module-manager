package com.yg.lspmodmanager;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Reads modules and scopes from a private copy of LSPosed's modules_config.db. */
final class LspRepository {
    private static final String DB_NAME = "modules_config.db";

    static final class ScopeApp {
        final String pkg;
        final String label;
        final int userId;

        ScopeApp(String pkg, String label, int userId) {
            this.pkg = pkg;
            this.label = label;
            this.userId = userId;
        }
    }

    static final class ModuleInfo {
        final String pkg;
        final String label;
        final String apkPath;
        final boolean enabled;
        final List<ScopeApp> scopes = new ArrayList<>();

        ModuleInfo(String pkg, String label, String apkPath, boolean enabled) {
            this.pkg = pkg;
            this.label = label;
            this.apkPath = apkPath;
            this.enabled = enabled;
        }
    }

    static final class Snapshot {
        final List<ModuleInfo> modules;
        final int scopeRows;

        Snapshot(List<ModuleInfo> modules, int scopeRows) {
            this.modules = modules;
            this.scopeRows = scopeRows;
        }
    }

    private final Context ctx;

    LspRepository(Context context) {
        this.ctx = context.getApplicationContext();
    }

    Snapshot load() throws IOException {
        File dir = new File(ctx.getCacheDir(), "lsp_snapshot");
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IOException("创建配置快照目录失败");
        }
        Exception lastError = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            deleteSnapshotFiles(dir);
            try {
                RootShell.Result result = RootShell.run(buildSnapshotScript(dir), 45);
                if (result.code != 0 || !result.output.contains("SNAPSHOT_OK")) {
                    String description = describeFailure(result);
                    if (result.output.contains("LSPDB_WAL_COPY_FAIL")
                            || result.output.contains("LSPDB_COPY_FAIL")) {
                        lastError = new IOException(description);
                        continue;
                    }
                    throw new IOException(description);
                }

                SQLiteDatabase db = null;
                try {
                    File dbFile = new File(dir, DB_NAME);
                    db = SQLiteDatabase.openDatabase(dbFile.getAbsolutePath(), null,
                            SQLiteDatabase.OPEN_READONLY);
                    if (!quickCheckOk(db)) {
                        throw new IOException("配置库快照校验失败");
                    }
                    return read(db);
                } finally {
                    if (db != null) {
                        try {
                            db.close();
                        } catch (RuntimeException ignored) {
                        }
                    }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("读取被中断", e);
            } catch (IOException e) {
                if (e.getMessage() != null && e.getMessage().contains("快照校验失败")) {
                    lastError = e;
                } else {
                    throw e;
                }
            } catch (Exception e) {
                lastError = e;
            }
        }
        String message = lastError == null || lastError.getMessage() == null
                ? "读取 LSPosed 配置失败"
                : lastError.getMessage();
        throw new IOException(message, lastError);
    }

    private static void deleteSnapshotFiles(File dir) {
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        for (File file : files) {
            if (file.getName().startsWith(DB_NAME)) {
                //noinspection ResultOfMethodCallIgnored
                file.delete();
            }
        }
    }

    private static String buildSnapshotScript(File dir) {
        String dst = shellQuote(dir.getAbsolutePath());
        return "export PATH=/system/bin:/system/xbin:$PATH\n"
                + "SRC=/data/adb/lspd/config/" + DB_NAME + "\n"
                + "DST=" + dst + "\n"
                + "if [ ! -f \"$SRC\" ]; then echo LSPDB_MISSING; exit 11; fi\n"
                + "rm -f \"$DST/" + DB_NAME + "\" \"$DST/" + DB_NAME + "-wal\" \"$DST/"
                + DB_NAME + "-shm\"\n"
                + "if ! cp \"$SRC\" \"$DST/" + DB_NAME + "\"; then echo LSPDB_COPY_FAIL; exit 12; fi\n"
                + "if [ -f \"$SRC-wal\" ]; then cp \"$SRC-wal\" \"$DST/" + DB_NAME
                + "-wal\" || { echo LSPDB_WAL_COPY_FAIL; exit 13; }; fi\n"
                + "OWNER=$(stat -c %u \"$DST\" 2>/dev/null || true)\n"
                + "if [ -n \"$OWNER\" ]; then chown \"$OWNER\" \"$DST\"/modules_config.db* 2>/dev/null || true; fi\n"
                + "chmod 644 \"$DST\"/modules_config.db* 2>/dev/null || true\n"
                + "echo SNAPSHOT_OK\n";
    }

    private static String shellQuote(String value) {
        return "'" + value.replace("'", "'\\''") + "'";
    }

    private static String describeFailure(RootShell.Result result) {
        String out = compact(result.output, 220);
        if (result.output.contains("LSPDB_MISSING")) {
            return "未找到 LSPosed 配置库 /data/adb/lspd/config/" + DB_NAME;
        }
        if (result.output.contains("Permission denied")) {
            return "root 读取被拒绝，请检查 Root 授权";
        }
        if (result.output.contains("LSPDB_WAL_COPY_FAIL")) {
            return "配置库正在更新，重试后仍读取失败";
        }
        if (result.code != 0) {
            return "root 执行失败（退出码 " + result.code + "）" + (out.isEmpty() ? "" : "：" + out);
        }
        if (out.isEmpty()) {
            return "root 没有返回结果，请检查 Root 授权";
        }
        return "没有生成配置库快照：" + out;
    }

    private static String compact(String text, int max) {
        if (text == null) {
            return "";
        }
        String value = text.replace('\n', ' ').replace('\r', ' ').trim();
        return value.length() <= max ? value : value.substring(0, max) + "…";
    }

    private static boolean quickCheckOk(SQLiteDatabase db) {
        try (Cursor cursor = db.rawQuery("PRAGMA quick_check", null)) {
            if (!cursor.moveToFirst()) {
                return false;
            }
            do {
                String value = cursor.getString(0);
                if (!"ok".equalsIgnoreCase(value)) {
                    return false;
                }
            } while (cursor.moveToNext());
            return true;
        }
    }

    private Snapshot read(SQLiteDatabase db) {
        PackageManager pm = ctx.getPackageManager();
        int currentUser = android.os.Process.myUid() / 100000;
        List<ModuleInfo> modules = new ArrayList<>();
        Map<String, ModuleInfo> byPkg = new LinkedHashMap<>();

        try (Cursor cursor = db.rawQuery(
                "SELECT m.module_pkg_name, COALESCE(m.apk_path, '') AS apk_path, "
                        + "COALESCE(s.enabled, 0) AS enabled "
                        + "FROM modules m LEFT JOIN modules_state s "
                        + "ON s.module_pkg_name = m.module_pkg_name AND s.user_id = ? "
                        + "ORDER BY m.module_pkg_name COLLATE NOCASE",
                new String[]{String.valueOf(currentUser)})) {
            int iName = cursor.getColumnIndexOrThrow("module_pkg_name");
            int iPath = cursor.getColumnIndexOrThrow("apk_path");
            int iEnabled = cursor.getColumnIndexOrThrow("enabled");
            while (cursor.moveToNext()) {
                String pkg = cursor.getString(iName);
                ModuleInfo module = new ModuleInfo(
                        pkg,
                        appLabel(pm, pkg),
                        cursor.getString(iPath),
                        cursor.getInt(iEnabled) != 0);
                modules.add(module);
                byPkg.put(pkg, module);
            }
        }

        int scopeRows = 0;
        try (Cursor cursor = db.rawQuery(
                "SELECT module_pkg_name, app_pkg_name, user_id FROM scope "
                        + "ORDER BY user_id ASC, app_pkg_name COLLATE NOCASE", null)) {
            int iModule = cursor.getColumnIndexOrThrow("module_pkg_name");
            int iApp = cursor.getColumnIndexOrThrow("app_pkg_name");
            int iUser = cursor.getColumnIndexOrThrow("user_id");
            while (cursor.moveToNext()) {
                ModuleInfo module = byPkg.get(cursor.getString(iModule));
                if (module == null) {
                    continue;
                }
                String appPkg = cursor.getString(iApp);
                module.scopes.add(new ScopeApp(appPkg, appLabel(pm, appPkg), cursor.getInt(iUser)));
                scopeRows++;
            }
        }

        Collections.sort(modules, new Comparator<ModuleInfo>() {
            @Override
            public int compare(ModuleInfo a, ModuleInfo b) {
                if (a.enabled != b.enabled) {
                    return a.enabled ? -1 : 1;
                }
                int labelOrder = a.label.compareToIgnoreCase(b.label);
                return labelOrder != 0 ? labelOrder : a.pkg.compareToIgnoreCase(b.pkg);
            }
        });
        return new Snapshot(modules, scopeRows);
    }

    private static String appLabel(PackageManager pm, String pkg) {
        if ("android".equals(pkg)) {
            return "Android 系统核心";
        }
        if ("system".equals(pkg)) {
            return "System Server";
        }
        try {
            ApplicationInfo info = pm.getApplicationInfo(pkg, 0);
            CharSequence label = pm.getApplicationLabel(info);
            if (label != null && label.length() > 0) {
                return label.toString();
            }
        } catch (PackageManager.NameNotFoundException | RuntimeException ignored) {
        }
        return pkg;
    }
}
