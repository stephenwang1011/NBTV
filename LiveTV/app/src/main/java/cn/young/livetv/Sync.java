package cn.young.livetv;

import java.net.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import android.content.*;

final class Sync {
    static final ExecutorService queue=Executors.newSingleThreadExecutor();
    final LocalStore db;
    final String url,key;
    static final Map<String,Long> failures=new ConcurrentHashMap<>();
    Sync(Context context,String url){
        this.db=LocalStore.get(context);this.url=url;key=LocalStore.key("list",url);
    }
    static void conditional(HttpURLConnection c,LocalStore.Entry old){
        if(old.etag!=null)c.setRequestProperty("If-None-Match",old.etag);
        if(old.modified>0)c.setIfModifiedSince(old.modified);
    }
    static LocalStore.Entry meta(HttpURLConnection c){
        LocalStore.Entry e=new LocalStore.Entry();
        e.etag=c.getHeaderField("ETag");e.modified=c.getLastModified();e.stamp=System.currentTimeMillis();
        return e;
    }
    static boolean delayed(String key){
        Long t=failures.get(key);
        return t!=null && Freshness.fresh(t,System.currentTimeMillis(),Freshness.RETRY);
    }
    static List<Station> parse(String raw)throws IOException{
        String header=raw.trim();
        if(!header.startsWith("#EXTM3U")&&!header.startsWith("#EXTINF:")&&!header.startsWith("\ufeff#EXTM3U"))
            throw new IOException("Unexpected playlist response");
        List<Station> items=Station.parse(new BufferedReader(new StringReader(raw)));
        if(items.isEmpty())throw new IOException("Empty playlist");
        return items;
    }
    List<Station> cached(){
        try{return parse(db.playlist(key));}catch(Exception e){return Collections.emptyList();}
    }
    List<Station> update(boolean force,boolean hasLocal)throws Exception{
        db.getWritableDatabase().delete("entry","kind='route' AND stamp<=?",new String[]{String.valueOf(System.currentTimeMillis())});
        LocalStore.Entry old=db.read(key);
        if(!force && hasLocal && (Freshness.fresh(old.stamp,System.currentTimeMillis(),Freshness.LIST)||delayed(key)))return null;
        HttpURLConnection c=Artwork.open(url);
        try{
            c.setInstanceFollowRedirects(false);c.setReadTimeout(30000);
            if(hasLocal&&!force)conditional(c,old);
            int status=c.getResponseCode();
            if(status==304 && hasLocal){
                old.stamp=System.currentTimeMillis();db.put(key,"list",old);return null;
            }
            if(status!=200)throw new IOException();
            StringBuilder raw=new StringBuilder();
            try(Reader input=new InputStreamReader(c.getInputStream(),"UTF-8")){
                char[] buf=new char[16384];
                for(int n;(n=input.read(buf))!=-1;){
                    if(raw.length()+n>8*1024*1024)throw new IOException();
                    raw.append(buf,0,n);
                }
            }
            List<Station> items=parse(raw.toString());
            db.replacePlaylist(key,Vault.save(raw.toString()),meta(c));
            failures.remove(key);
            return items;
        }catch(Exception ex){failures.put(key,System.currentTimeMillis());throw ex;}
        finally{c.disconnect();}
    }
    Guide updateGuide(String address,boolean force)throws Exception{
        String k=LocalStore.key("epg",address);
        long now=System.currentTimeMillis();
        LocalStore.Entry old=db.read(k);
        if(!force && (Freshness.guideFresh(old.stamp,now)||delayed(k)))return null;
        HttpURLConnection c=Artwork.open(address);
        try{
            c.setReadTimeout(45000);
            if(!force)conditional(c,old);
            int code=c.getResponseCode();
            if(code==304){
                old.stamp=now;db.put(k,"epg",old);return null;
            }
            if(code!=200)throw new IOException();
            Guide fresh;
            try(InputStream in=c.getInputStream()){fresh=Guide.parse(in,now);}
            if(fresh.data.isEmpty())throw new IOException();
            db.merge(k,fresh,meta(c),now);
            failures.remove(k);
            return db.guide(k,now);
        }catch(Exception e){failures.put(k,now);throw e;}
        finally{c.disconnect();}
    }
}
