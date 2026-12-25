package de.danoeh.antennapod.storage.importexport;

import android.content.Context;
import android.content.pm.PackageManager;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;
import android.net.Uri;

import org.apache.commons.io.FileUtils;
import org.apache.commons.io.IOUtils;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

public class FullBackup {
    private static final String ENTRY_DATABASE = "database.db";
    private static final String ENTRY_SETTINGS = "settings.json";
    private static final String JSON_FORMAT = "format";
    private static final String JSON_APP_VERSION = "appVersionCode";
    private static final String JSON_PREFERENCES = "preferences";
    private static final int FORMAT = 1;
    private static final int MAX_SETTINGS_BYTES = 5 * 1024 * 1024;

    public static void save(Uri uri, Context context) throws IOException {
        try (OutputStream stream = context.getContentResolver().openOutputStream(uri, "wt")) {
            if (stream == null) {
                throw new IOException("Unable to open file");
            }
            save(stream, context);
        }
    }

    public static void restore(Uri uri, Context context) throws IOException {
        try (InputStream stream = context.getContentResolver().openInputStream(uri)) {
            if (stream == null) {
                throw new IOException("Unable to open file");
            }
            restore(stream, context);
        }
    }

    static void save(OutputStream stream, Context context) throws IOException {
        ZipOutputStream zip = new ZipOutputStream(stream);
        zip.putNextEntry(new ZipEntry(ENTRY_SETTINGS));
        zip.write(createSettings(context).getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
        zip.putNextEntry(new ZipEntry(ENTRY_DATABASE));
        DatabaseExporter.exportToStream(zip, context);
        zip.closeEntry();
        zip.finish();
        zip.flush();
    }

    static void restore(InputStream stream, Context context) throws IOException {
        File database = File.createTempFile("full_backup", ".db", context.getCacheDir());
        try {
            SettingsBackup settings = null;
            boolean hasDatabase = false;
            ZipInputStream zip = new ZipInputStream(stream);
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                if (ENTRY_SETTINGS.equals(entry.getName())) {
                    settings = readSettings(zip, context);
                } else if (ENTRY_DATABASE.equals(entry.getName())) {
                    FileUtils.copyToFile(zip, database);
                    hasDatabase = true;
                }
            }
            if (settings == null || !hasDatabase || !isDatabase(database)) {
                throw new IOException(context.getString(R.string.full_backup_invalid));
            }
            try (InputStream databaseStream = new FileInputStream(database)) {
                DatabaseExporter.importBackup(databaseStream, context);
            }
            settings.restore(context);
        } finally {
            FileUtils.deleteQuietly(database);
        }
    }

    private static boolean isDatabase(File file) {
        try (SQLiteDatabase database = SQLiteDatabase.openDatabase(
                file.getAbsolutePath(), null, SQLiteDatabase.OPEN_READONLY)) {
            return database.getVersion() > 0;
        } catch (SQLiteException e) {
            return false;
        }
    }

    private static String createSettings(Context context) throws IOException {
        try {
            return new JSONObject()
                    .put(JSON_FORMAT, FORMAT)
                    .put(JSON_APP_VERSION, getAppVersion(context))
                    .put(JSON_PREFERENCES, SettingsBackup.export(context))
                    .toString();
        } catch (JSONException e) {
            throw new IOException(e);
        }
    }

    private static SettingsBackup readSettings(InputStream stream, Context context) throws IOException {
        byte[] bytes = new byte[MAX_SETTINGS_BYTES];
        int length = IOUtils.read(stream, bytes);
        if (length == MAX_SETTINGS_BYTES) {
            throw new IOException(context.getString(R.string.full_backup_invalid));
        }
        try {
            JSONObject json = new JSONObject(new String(bytes, 0, length, StandardCharsets.UTF_8));
            if (json.getInt(JSON_FORMAT) > FORMAT || json.getInt(JSON_APP_VERSION) > getAppVersion(context)) {
                throw new IOException(context.getString(R.string.import_no_downgrade));
            }
            return SettingsBackup.parse(json.getJSONObject(JSON_PREFERENCES));
        } catch (JSONException e) {
            throw new IOException(context.getString(R.string.full_backup_invalid), e);
        }
    }

    private static int getAppVersion(Context context) throws IOException {
        try {
            return context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionCode;
        } catch (PackageManager.NameNotFoundException e) {
            throw new IOException(e);
        }
    }
}
