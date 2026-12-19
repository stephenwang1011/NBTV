package cn.young.livetv;

import android.app.Instrumentation;
import android.os.Bundle;
import android.net.Uri;
import android.content.Context;
import android.widget.ImageView;
import androidx.media3.datasource.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

public class CacheChecks extends Instrumentation {
    boolean second;
    @Override public void onCreate(Bundle args){
        second=args!=null && "1".equals(args.getString("offline"));start();
    }
    void check(boolean b,String msg){if(!b)throw new AssertionError(msg);}
    void httpChecks(Context ctx)throws Exception{
        try(ServerSocket server=new ServerSocket(0,4,InetAddress.getByName("127.0.0.1"))){
            server.setSoTimeout(5000);
            Sync feed=new Sync(ctx,"http://127.0.0.1:"+server.getLocalPort()+"/test.m3u");
            FutureTask<Integer> mock=new FutureTask<>(()->{
                for(int i=0;i<3;i++)try(Socket s=server.accept()){
                    BufferedReader r=new BufferedReader(new InputStreamReader(s.getInputStream()));
                    boolean validator=false;
                    for(String h;(h=r.readLine())!=null&&!h.isEmpty();)
                        if(h.toLowerCase(Locale.ROOT).startsWith("if-none-match:")&&h.contains("v1"))validator=true;
                    String payload=i==0?"#EXTM3U\n#EXTINF:-1,Example\nhttps://cdn.invalid/live\n":"";
                    String response="HTTP/1.1 "+(i==1?"304 Not Modified":"200 OK")+"\r\nConnection: close\r\nETag: \"v1\"\r\nContent-Length: "+payload.length()+"\r\n\r\n"+payload;
                    s.getOutputStream().write(response.getBytes("UTF-8"));
                    if(i==1&&!validator)return -1;
                }
                return 3;
            });
            new Thread(mock).start();
            check(feed.update(false,false).size()==1,"200");
            check(feed.update(false,true)==null,"no download");
            LocalStore.Entry old=feed.db.read(feed.key);old.stamp-=Freshness.LIST;
            feed.db.put(feed.key,"list",old);
            check(feed.update(false,true)==null && feed.db.read(feed.key).stamp>old.stamp,"304");
            try{feed.update(true,true);throw new AssertionError("empty response");}catch(IOException expected){}
            check(feed.cached().size()==1 && mock.get()==3,"HTTP request count");
        }
    }
    static final String source="https://cache.example.invalid/one.m3u",logo="https://logo.invalid/one.png";
    static final String xml="https://guide.example.invalid/live.xml";
    static final String stream="https://example.invalid/1";
    static class Redirect implements DataSource {
        String origin,last,dest;
        boolean reject;
        int requests;
        public long open(DataSpec s)throws IOException{
            last=s.uri.toString();requests++;
            if(!last.equals(stream)&&reject)throw new IOException();
            return 1;
        }
        public int read(byte[] b,int i,int j){return -1;}
        public void addTransferListener(TransferListener l){}
        public Uri getUri(){return Uri.parse(dest);}
        public void close(){}
    }
    @Override public void onStart(){
        Bundle result=new Bundle();
        try{
            Context ctx=getTargetContext();
            Sync sync=new Sync(ctx,source);
            LocalStore db=sync.db;
            long now=System.currentTimeMillis();
            LocalStore.Entry meta=new LocalStore.Entry();meta.stamp=now;
            String feed=LocalStore.key("epg",xml);
            Redirect fake=new Redirect();fake.dest="https://cdn.invalid/hls.m3u8?expires="+(now/1000+3600);
            LiveSource.Routes routes=new LiveSource.Routes(); routes.select(stream);
            LiveSource media=new LiveSource(db,fake,routes);
            DataSpec spec=new DataSpec(Uri.parse(stream));
            if(!second){
                db.purge();
                httpChecks(ctx);
                StringBuilder raw=new StringBuilder("#EXTM3U x-tvg-url=\""+xml+"\"\n");
                for(int i=0;i<1100;i++)raw.append("#EXTINF:-1 tvg-id=\"abc\" group-title=\"News\",Station"+i+"\n"+stream+"\n");
                db.replacePlaylist(sync.key,Vault.save(raw.toString()),meta);
                String m="<tv><programme channel='abc' start='20250101080000 +0800' stop='20250101083000 +0800'><title>Sample</title></programme></tv>";
                check(Guide.parse(new ByteArrayInputStream(m.getBytes("UTF-8")),1735689600000L).data.size()==1,"XMLTV");
                Guide guide=new Guide();
                guide.data.put("abc",Arrays.asList(new Guide.Show("Before",now-1000,now+3600000)));
                db.merge(feed,guide,meta,now);
                guide.data.put("abc",Arrays.asList(new Guide.Show("After",now-1000,now+3600000)));
                db.merge(feed,guide,meta,now);
                ByteArrayOutputStream out=new ByteArrayOutputStream();
                android.graphics.Bitmap.createBitmap(4,4,android.graphics.Bitmap.Config.ARGB_8888)
                    .compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);
                meta.value=out.toByteArray();db.put(LocalStore.key("logo",logo),"logo",meta);
                media.open(spec);media.close();
                check(fake.last.equals(stream),"initial resolve");
            }else{
                media.open(spec);media.close();
                check(fake.last.startsWith("https://cdn.invalid/"),"cached redirect");
                fake.reject=true;media.open(spec);media.close();
                check(fake.requests==3 && fake.last.equals(stream),"expired CDN retry");
            }
            List<Station> entries=sync.cached();
            check(entries.size()==1100,"list restore");
            check(sync.update(false,true)==null,"fresh list");
            check(sync.updateGuide(xml,false)==null,"fresh guide");
            Guide g=db.guide(feed,now);
            check(g.programmes(entries.get(0)).size()==1 && g.current(entries.get(0),now).title.equals("After"),"guide merge");
            Artwork art=new Artwork();ImageView[] img=new ImageView[1];
            runOnMainSync(()->{img[0]=new ImageView(ctx);art.bind(img[0],logo);});
            art.worker.shutdown();art.worker.awaitTermination(5,TimeUnit.SECONDS);
            check(art.images.get(logo)!=null,"disk logo");
            if(second){
                boolean failed=false;
                try{sync.update(true,true);}catch(IOException expected){failed=true;}
                check(failed&&sync.cached().size()==1100,"failure fallback");
            }
            RefreshJob.schedule(ctx,true);
            check(((android.app.job.JobScheduler)ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE)).getAllPendingJobs().size()>0,"scheduler");
            RefreshJob.schedule(ctx,false);
            result.putString("status",second?"PASS cold restore, disk logo, EPG, redirect reuse and failover, unavailable source":"PASS encrypted list, 1100 channels, EPG, logo, redirect, scheduler");
            finish(-1,result);
        }catch(Throwable e){result.putString("failure",android.util.Log.getStackTraceString(e));finish(1,result);}
    }
}
