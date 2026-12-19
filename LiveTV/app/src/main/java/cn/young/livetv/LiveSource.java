package cn.young.livetv;

import android.net.Uri;
import androidx.media3.datasource.*;
import java.io.*;
import java.util.*;

final class LiveSource implements DataSource {
    private final LocalStore store;
    private final DataSource upstream;
    private final Routes routes;
    static final class Routes {
        volatile String original="";
        volatile boolean used;
        volatile boolean bypass;
        void select(String url){original=url;used=false;bypass=false;}
    }
    LiveSource(LocalStore db,DataSource source,Routes routes){
        store=db;upstream=source;this.routes=routes;
    }
    @Override public long open(DataSpec spec)throws IOException{
        String url=spec.uri.toString();
        if(!url.equals(routes.original)||!url.startsWith("https://")||spec.httpMethod!=DataSpec.HTTP_METHOD_GET)
            return upstream.open(spec);
        String key=LocalStore.key("route",url);
        String saved="";
        try{
            LocalStore.Entry entry=store.read(key);
            if(!routes.bypass && entry.value!=null && entry.stamp>System.currentTimeMillis())
                saved=Vault.read(new String(entry.value,"UTF-8"));
        }catch(Exception ignored){}
        if(!saved.isEmpty() && Freshness.expiry(saved,System.currentTimeMillis())!=0){
            try{
                long bytes=upstream.open(spec.withUri(Uri.parse(saved)));
                routes.used=true;
                return bytes;
            }catch(IOException rejected){
                try{upstream.close();}catch(IOException ignored){}
                routes.bypass=true;
                try{store.remove(key);}catch(RuntimeException ignored){}
            }
        }
        long bytes=upstream.open(spec);
        Uri uri=upstream.getUri();
        if(uri!=null&&!uri.equals(spec.uri)){
            String dest=uri.toString();
            long now=System.currentTimeMillis();
            long until=Freshness.expiry(dest,now);
            Map<String,List<String>> headers=upstream.getResponseHeaders();
            for(Map.Entry<String,List<String>> h:headers.entrySet()){
                if("Cache-Control".equalsIgnoreCase(h.getKey()) && h.getValue().toString().toLowerCase(Locale.ROOT).contains("no-store"))until=0;
            }
            if(until>now)try{
                LocalStore.Entry row=new LocalStore.Entry();
                row.stamp=until;row.value=Vault.save(dest).getBytes("UTF-8");
                store.put(key,"route",row);
            }catch(Exception ignored){}
        }
        return bytes;
    }
    @Override public void addTransferListener(TransferListener listener){upstream.addTransferListener(listener);}
    @Override public int read(byte[] buffer,int offset,int length)throws IOException{return upstream.read(buffer,offset,length);}
    @Override public Uri getUri(){return upstream.getUri();}
    @Override public Map<String,List<String>> getResponseHeaders(){return upstream.getResponseHeaders();}
    @Override public void close()throws IOException{upstream.close();}
}
