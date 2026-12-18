package com.sandrox.puntivia.inspector;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import android.os.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import org.json.*;

/** User-authored stars never share diagnostic retention. A serial worker owns persistence. */
final class InspectorStars implements AutoCloseable {
    static final class Item {
        final String id, name;
        final int kind;
        final List<InspectorPlace> points;
        final Double radiusMeters;
        final String regionId;
        final InspectorObjectDisplay display;
        Item(String id, String name, int kind, List<InspectorPlace> points) {
            this(id,name,kind,points,null,null);
        }
        Item(String id,String name,int kind,List<InspectorPlace> points,Double radiusMeters,String regionId) {
            this(id, name, kind, points, radiusMeters, regionId, InspectorObjectDisplay.DEFAULT);
        }
        Item withDisplay(InspectorObjectDisplay value) {
            return new Item(id, name, kind, points, radiusMeters, regionId, value);
        }
        Item(String id, String name, int kind, List<InspectorPlace> points, Double radiusMeters, String regionId, InspectorObjectDisplay display) {
            this.display = display;
            this.radiusMeters=radiusMeters; this.regionId=regionId;
            this.id = id;
            this.name = name;
            this.kind = kind;
            this.points = new ArrayList<>(points);
            if (kind < 0 || kind > 3 || points.size() < (kind==3?1:kind+1) || (kind==3 && (radiusMeters==null || !Double.isFinite(radiusMeters) || radiusMeters<=0)))
                throw new IllegalArgumentException("Invalid starred geometry");
        }
        String title() {
            return name.isEmpty() ? points.get(0).title() : name;
        }
        String detail() {
            return points.get(0).address;
        }
        String listTitle() {
            InspectorPlace point = points.get(0);
            return kind == 0 && name.isEmpty() && point.name.isEmpty() && point.address.isEmpty()
                    ? axes(point) : title();
        }
        private String axes(InspectorPlace place) {
            return String.format(Locale.ROOT, "%.8f°%s\n%.8f°%s",
                    Math.abs(place.point.longitude), place.point.longitude < 0 ? "W" : "E",
                    Math.abs(place.point.latitude), place.point.latitude < 0 ? "S" : "N");
        }
        String listDetail() {
            InspectorPlace point=points.get(0);
            if(!point.address.isEmpty())return point.address.equals(title())?"":point.address;
            if(!point.name.isEmpty())return point.name.equals(title())?"":point.name;
            if(name.isEmpty())return InspectorCoordinateText.systemName(point.point.coordinateSystem);
            return axes(point) + "\n" + InspectorCoordinateText.systemName(point.point.coordinateSystem);
        }
        String json() throws JSONException {
            JSONArray all = new JSONArray();
            for (InspectorPlace p : points) all.put(p.json());
            return new JSONObject().put("id", id).put("name", name).put("kind", kind).put("points", all).put("radiusMeters",radiusMeters).put("regionId",regionId).put("display",display.json()).toString();
        }
        static Item read(String raw) throws JSONException {
            JSONObject value = new JSONObject(raw);
            JSONArray all = value.getJSONArray("points");
            List<InspectorPlace> points = new ArrayList<>();
            for (int i = 0; i < all.length(); i++) points.add(InspectorPlace.read(all.getJSONObject(i)));
            return new Item(value.getString("id"), value.getString("name"), value.getInt("kind"), points, value.has("radiusMeters")?value.getDouble("radiusMeters"):null, value.has("regionId")?value.getString("regionId"):null, InspectorObjectDisplay.read(value));
        }
    }
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final SQLiteOpenHelper database;
    private boolean closed;
    Runnable mapChanged;
    InspectorStars(Context context) {
        database = new SQLiteOpenHelper(context.getApplicationContext(), "puntivia-stars.sqlite", null, 1) {
            public void onCreate(SQLiteDatabase db) {
                db.execSQL("CREATE TABLE stars(id TEXT PRIMARY KEY, name TEXT NOT NULL,address TEXT NOT NULL,kind "
                           + "INTEGER NOT NULL,updated INTEGER NOT NULL,payload TEXT NOT NULL)");
                db.execSQL("CREATE INDEX stars_order ON stars(updated DESC,id)");
            }
            public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
                throw new IllegalStateException("Unsupported stars schema migration");
            }
        };
    }
    void load(String query, int offset, boolean pointsOnly, BiConsumer<List<Item>, Exception> callback) {
        execute(() -> {
            List<Item> rows = new ArrayList<>();
            try (Cursor cursor = database.getReadableDatabase().rawQuery(
                     "SELECT payload FROM stars WHERE (instr(lower(name),lower(?))>0 OR "
                     + "instr(lower(address),lower(?))>0)"
                         + (pointsOnly ? " AND kind=0" : "") + " ORDER BY updated DESC,id LIMIT 51 OFFSET ?",
                     new String[] {query, query, Integer.toString(offset)})) {
                while (cursor.moveToNext()) rows.add(Item.read(cursor.getString(0)));
            }
            return rows;
        }, callback);
    }
    void save(Item item, Consumer<Exception> done) {
        execute(() -> {
            put(item);
            return true;
        }, (value, error) -> { done.accept(error); if(error==null&&mapChanged!=null)mapChanged.run(); });
    }
    /** Display changes neither move a row to the front nor resurrect deleted stars. */
    void updateDisplay(String id, InspectorObjectDisplay display, BiConsumer<Item,Exception> done) {
        execute(() -> {
            SQLiteDatabase db = database.getWritableDatabase();
            Item saved;
            try (Cursor cursor = db.rawQuery("SELECT payload FROM stars WHERE id=?", new String[]{id})) {
                if (!cursor.moveToFirst()) throw new SQLiteException("Star no longer exists");
                saved = Item.read(cursor.getString(0)).withDisplay(display);
            }
            ContentValues values = new ContentValues();
            values.put("payload", saved.json());
            if (db.update("stars", values, "id=?", new String[]{id}) != 1)
                throw new SQLiteException("Unable to update star");
            return saved;
        }, (saved, error) -> {
            done.accept(saved, error);
            if (error == null && mapChanged != null) mapChanged.run();
        });
    }
    /** Repeated adds preserve an existing point's name and metadata. */
    void add(Item proposed, BiConsumer<Item,Exception> done) {
        execute(() -> {
            try (Cursor cursor = database.getReadableDatabase().rawQuery("SELECT payload FROM stars WHERE id=?", new String[]{proposed.id})) {
                if (cursor.moveToFirst()) return Item.read(cursor.getString(0));
            }
            put(proposed); return proposed;
        }, (value,error) -> { done.accept(value,error); if(error==null&&mapChanged!=null)mapChanged.run(); });
    }
    private void put(Item item) throws Exception {
        ContentValues values = new ContentValues();
        values.put("id", item.id);
        values.put("name", item.title());
        values.put("address", item.detail());
        values.put("kind", item.kind);
        values.put("updated", System.currentTimeMillis());
        values.put("payload", item.json());
        if (database.getWritableDatabase().insertWithOnConflict(
                "stars", null, values, SQLiteDatabase.CONFLICT_REPLACE)
            == -1)
            throw new SQLiteException("Unable to save star");
    }
    void remove(Item item, Consumer<Exception> done) {
        execute(() -> {
            database.getWritableDatabase().delete("stars", "id=?", new String[] {item.id});
            return true;
        }, (value, error) -> { done.accept(error); if(error==null&&mapChanged!=null)mapChanged.run(); });
    }
    /** Map restoration never inherits the list's query, kind filter or page limit. */
    void snapshot(BiConsumer<List<Item>,Exception> done) {
        execute(() -> {
            List<Item> result=new ArrayList<>();
            try(Cursor cursor=database.getReadableDatabase().rawQuery("SELECT payload FROM stars ORDER BY id",null)) {
                while(cursor.moveToNext())result.add(Item.read(cursor.getString(0)));
            }
            return result;
        },done);
    }
    private <T> void execute(Callable<T> action, BiConsumer<T, Exception> done) {
        if (closed) {
            done.accept(null, new IllegalStateException("Stars store is closed"));
            return;
        }
        worker.execute(() -> {
            T result = null;
            Exception error = null;
            try {
                result = action.call();
            } catch (Exception failure) {
                error = failure;
            }
            T value = result;
            Exception failure = error;
            main.post(() -> {
                if (!closed)
                    done.accept(value, failure);
            });
        });
    }
    public void close() {
        closed = true;
        worker.execute(database::close);
        worker.shutdown();
    }
}
