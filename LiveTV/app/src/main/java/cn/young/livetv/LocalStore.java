package cn.young.livetv;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

final class LocalStore extends SQLiteOpenHelper {
    private static LocalStore instance;
    static synchronized LocalStore get(Context context){
        if(instance==null)instance=new LocalStore(context.getApplicationContext());
        return instance;
    }
    private LocalStore(Context c){super(c,"live-cache.db",null,1);setWriteAheadLoggingEnabled(true);}
    @Override public void onCreate(SQLiteDatabase db){
        db.execSQL("CREATE TABLE entry(k TEXT PRIMARY KEY,kind TEXT,stamp INTEGER,etag TEXT,modified INTEGER,value BLOB)");
        db.execSQL("CREATE TABLE shows(feed TEXT,channel TEXT,start INTEGER,stop INTEGER,title TEXT,PRIMARY KEY(feed,channel,start))");
        db.execSQL("CREATE TABLE chunks(k TEXT,n INTEGER,part TEXT,PRIMARY KEY(k,n))");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int from,int to){throw new IllegalStateException();}
    static String key(String kind,String url){
        try{
            byte[] bytes=MessageDigest.getInstance("SHA-256").digest(url.getBytes(StandardCharsets.UTF_8));
            return kind+Base64.encodeToString(bytes,Base64.NO_WRAP);
        }catch(Exception impossible){throw new AssertionError(impossible);}
    }
    static final class Entry {
        long stamp,modified;
        String etag;
        byte[] value;
    }
    Entry read(String k){
        Entry e=new Entry();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT stamp,etag,modified,value FROM entry WHERE k=?",new String[]{k})){
            if(c.moveToFirst()){
                e.stamp=c.getLong(0);e.etag=c.getString(1);e.modified=c.getLong(2);e.value=c.getBlob(3);
            }
        }
        return e;
    }
    void put(String k,String kind,Entry e){
        SQLiteDatabase db=getWritableDatabase();
        db.execSQL("INSERT OR REPLACE INTO entry VALUES(?,?,?,?,?,?)",new Object[]{k,kind,e.stamp,e.etag,e.modified,e.value});
        if(kind.equals("logo")){
            db.execSQL("DELETE FROM entry WHERE kind='logo' AND k IN (SELECT k FROM entry WHERE kind='logo' ORDER BY stamp DESC LIMIT -1 OFFSET 1200)");
            if(android.database.DatabaseUtils.longForQuery(db,"SELECT coalesce(sum(length(value)),0) FROM entry WHERE kind='logo'",null)>32*1024*1024)
                db.execSQL("DELETE FROM entry WHERE k IN (SELECT k FROM entry WHERE kind='logo' ORDER BY stamp LIMIT 32)");
        }
    }
    void remove(String key){getWritableDatabase().delete("entry","k=?",new String[]{key});}
    void purge(){
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try{
            db.delete("entry",null,null);db.delete("shows",null,null);db.delete("chunks",null,null);
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }
    String playlist(String k){
        StringBuilder data=new StringBuilder();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT part FROM chunks WHERE k=? ORDER BY n",new String[]{k})){
            while(c.moveToNext())data.append(c.getString(0));
        }
        return Vault.read(data.toString());
    }
    void replacePlaylist(String k,String sealed,Entry meta){
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try{
            db.delete("chunks",null,null);
            db.delete("entry","kind='list'",null);
            // Stay below the per-row CursorWindow limit on older TVs.
            for(int i=0;i<sealed.length();i+=131072)
                db.execSQL("INSERT INTO chunks VALUES(?,?,?)",new Object[]{k,i,sealed.substring(i,Math.min(i+131072,sealed.length()))});
            put(k,"list",meta);
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }
    Guide guide(String key,long now){
        Guide result=new Guide();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT channel,start,stop,title FROM shows WHERE feed=? AND stop>? ORDER BY channel,start",
                new String[]{key,String.valueOf(now)})){
            while(c.moveToNext()){
                String channel=c.getString(0);
                List<Guide.Show> shows=result.data.get(channel);
                if(shows==null){shows=new ArrayList<>();result.data.put(channel,shows);}
                shows.add(new Guide.Show(c.getString(3),c.getLong(1),c.getLong(2)));
            }
        }
        return result;
    }
    void merge(String key,Guide incoming,Entry meta,long now){
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try{
            db.delete("shows","feed<>? OR stop<=?",new String[]{key,String.valueOf(now)});
            // Each daily XMLTV feed contains a complete schedule for the channels it lists.
            Guide existing=guide(key,now);
            try(SQLiteStatement write=db.compileStatement("INSERT OR REPLACE INTO shows VALUES(?,?,?,?,?)")){
                for(String channel:incoming.data.keySet()){
                    Map<Long,Guide.Show> old=new HashMap<>();
                    List<Guide.Show> previous=existing.data.get(channel);
                    if(previous!=null)for(Guide.Show p:previous)old.put(p.start,p);
                    for(Guide.Show p:incoming.data.get(channel)){
                        Guide.Show before=old.remove(p.start);
                        if(before!=null && before.end==p.end && before.title.equals(p.title))continue;
                        write.bindString(1,key);write.bindString(2,channel);write.bindLong(3,p.start);
                        write.bindLong(4,p.end);write.bindString(5,p.title);write.executeInsert();
                    }
                    for(Long start:old.keySet())db.delete("shows","feed=? AND channel=? AND start=?",
                            new String[]{key,channel,String.valueOf(start)});
                }
            }
            put(key,"epg",meta);
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }
}
