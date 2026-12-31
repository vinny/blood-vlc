package com.vinny.bloodvlc;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.ArrayList;
import java.util.List;

/**
 * Persistent media library and resume-position store matching blood_vlc.LIBRARY_SCHEMA_SQL.
 */
public final class MediaDb extends SQLiteOpenHelper {
    public static final class Entry {
        public final String uri;
        public final String title;
        public final int kind;
        public final long durationMs;
        public final long resumeMs;

        public Entry(String uri, String title, int kind, long durationMs, long resumeMs) {
            this.uri = uri;
            this.title = title;
            this.kind = kind;
            this.durationMs = durationMs;
            this.resumeMs = resumeMs;
        }
    }

    public MediaDb(Context context) {
        super(context, "blood_vlc_library.db", null, 1);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS media_items ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
                + "uri TEXT NOT NULL UNIQUE, "
                + "title TEXT NOT NULL, "
                + "artist TEXT NOT NULL DEFAULT '', "
                + "album TEXT NOT NULL DEFAULT '', "
                + "kind INTEGER NOT NULL, "
                + "duration_ms INTEGER NOT NULL DEFAULT 0, "
                + "size_bytes INTEGER NOT NULL DEFAULT 0, "
                + "resume_ms INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE IF NOT EXISTS playlists ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
                + "name TEXT NOT NULL UNIQUE)");
        db.execSQL("CREATE TABLE IF NOT EXISTS playlist_items ("
                + "playlist_id INTEGER NOT NULL, "
                + "position INTEGER NOT NULL, "
                + "media_id INTEGER NOT NULL, "
                + "PRIMARY KEY (playlist_id, position))");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        onCreate(db);
    }

    public void upsert(String uri, String title, int kind, long durationMs, long sizeBytes) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("uri", uri);
        cv.put("title", title);
        cv.put("kind", kind);
        cv.put("duration_ms", durationMs);
        cv.put("size_bytes", sizeBytes);
        long res = db.insertWithOnConflict("media_items", null, cv, SQLiteDatabase.CONFLICT_IGNORE);
        if (res == -1) {
            db.update("media_items", cv, "uri = ?", new String[]{uri});
        }
    }

    public void saveResume(String uri, long positionMs) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("resume_ms", Math.max(0L, positionMs));
        db.update("media_items", cv, "uri = ?", new String[]{uri});
    }

    public List<Entry> listAll() {
        List<Entry> out = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.query("media_items",
                new String[]{"uri", "title", "kind", "duration_ms", "resume_ms"},
                null, null, null, null, "id DESC")) {
            while (c.moveToNext()) {
                out.add(new Entry(
                        c.getString(0),
                        c.getString(1),
                        c.getInt(2),
                        c.getLong(3),
                        c.getLong(4)));
            }
        }
        return out;
    }

    public void createPlaylist(String name) {
        ContentValues cv = new ContentValues();
        cv.put("name", name);
        getWritableDatabase().insertWithOnConflict("playlists", null, cv, SQLiteDatabase.CONFLICT_IGNORE);
    }

    public List<String> listPlaylists() {
        List<String> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().query("playlists",
                new String[]{"name"}, null, null, null, null, "id ASC")) {
            while (c.moveToNext()) out.add(c.getString(0));
        }
        return out;
    }
}
