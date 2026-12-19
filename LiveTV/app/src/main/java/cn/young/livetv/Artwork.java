package cn.young.livetv;

import android.graphics.*;
import android.util.LruCache;
import android.widget.ImageView;
import java.io.*;
import java.net.*;
import java.util.concurrent.*;

final class Artwork {
    final ConcurrentHashMap<String,Long> checked=new ConcurrentHashMap<>();
    volatile int epoch;
    final ExecutorService worker=Executors.newFixedThreadPool(3);
    final LruCache<String,Bitmap> images=new LruCache<String,Bitmap>(4096){
        @Override protected int sizeOf(String key,Bitmap value){return 1+value.getByteCount()/1024;}
    };
    static HttpURLConnection open(String url)throws IOException{
        HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
        c.setConnectTimeout(6500);c.setReadTimeout(12000);
        c.setRequestProperty("User-Agent",BuildConfig.TV?"YoungLiveTV/2.2 (Android TV)":"YoungLive/2.2 (Android)");
        return c;
    }
    void reset(){epoch++;checked.clear();images.evictAll();}
    private static Bitmap decode(byte[] raw){
        BitmapFactory.Options opts=new BitmapFactory.Options();
        opts.inJustDecodeBounds=true;
        BitmapFactory.decodeByteArray(raw,0,raw.length,opts);
        opts.inJustDecodeBounds=false;
        opts.inSampleSize=Math.max(1,Math.max(opts.outWidth,opts.outHeight)/160);
        return BitmapFactory.decodeByteArray(raw,0,raw.length,opts);
    }
    private void display(ImageView target,String url,Bitmap logo,int generation,long saved){
        if(generation!=epoch || logo==null)return;
        images.put(url,logo);checked.put(url,saved);
        target.post(()->{if(generation==epoch && url.equals(target.getTag()))target.setImageBitmap(logo);});
    }
    void bind(ImageView target,String url){
        target.setTag(url);
        Bitmap b=images.get(url);
        target.setImageBitmap(b);
        Long stamp=checked.get(url);
        if(!url.startsWith("https://") || (b!=null && stamp!=null &&
                Freshness.fresh(stamp,System.currentTimeMillis(),Freshness.LOGO)))return;
        int generation=epoch;
        LocalStore db=LocalStore.get(target.getContext());
        worker.execute(()->{
            if(Thread.currentThread().isInterrupted())return;
            HttpURLConnection c=null;
            try{
                String key=LocalStore.key("logo",url);
                LocalStore.Entry old=db.read(key);
                if(old.value!=null){
                    Bitmap cached=decode(old.value);
                    display(target,url,cached,generation,old.stamp);
                    if(cached!=null && Freshness.fresh(old.stamp,System.currentTimeMillis(),Freshness.LOGO))return;
                }
                if(Sync.delayed(key)||generation!=epoch)return;
                c=open(url);Sync.conditional(c,old);
                if(c.getResponseCode()==304 && old.value!=null){
                    old.stamp=System.currentTimeMillis();
                    if(generation==epoch){db.put(key,"logo",old);checked.put(url,old.stamp);}
                    return;
                }
                if(c.getResponseCode()!=200)throw new IOException();
                try(InputStream in=c.getInputStream()){
                    ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                    byte[] chunk=new byte[8192];
                    for(int n;(n=in.read(chunk))!=-1;){
                        bytes.write(chunk,0,n);
                        if(bytes.size()>512*1024)return;
                    }
                    byte[] raw=bytes.toByteArray();
                    Bitmap logo=decode(raw);
                    if(logo==null)throw new IOException();
                    LocalStore.Entry entry=Sync.meta(c);entry.value=raw;
                    if(generation==epoch)db.put(key,"logo",entry);
                    display(target,url,logo,generation,entry.stamp);
                }
            }catch(IOException|RuntimeException ignored){
                Sync.failures.put(LocalStore.key("logo",url),System.currentTimeMillis());
            }finally{if(c!=null)c.disconnect();}
        });
    }
}
