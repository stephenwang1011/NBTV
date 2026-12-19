package cn.young.livetv;

import java.util.*;
import java.io.*;

public class PlaylistCheck {
    public static void main(String[] args) throws Exception {
        String[] cases={"https://example.net/live.m3u8","http://example.net/feed.flv",
            Station.HOST+"/abc/123?x=1.2","rtsp://example.net/stream","udp://@239.1.1.1:1234",
            "https://example.net/manifest.mpd","https://example.net/123","http://example.net/test.ts",
            "https://example.net/news.mp4","https://example.net/a.M3U8?arg=5","https://example.net/film.mkv"};
        StringBuilder text=new StringBuilder("#EXTM3U\n");
        for(String url:cases)text.append("#EXTINF:-1 group-title=\"Live, TV\",Title, news\n#EXTVLCOPT:test\n").append(url).append("\n");
        text.append("#EXTINF:-1,ignore\nfile:///bad\n#EXTINF:-1,blocked\nhttps://young3000-iptv-service.ms.show/test/proxy/foo\n");
        for(String protocol:new String[]{"rtmp","rtmps","rtp","rtsps"})
            text.append("#EXTINF:-1,skipped\n").append(protocol).append("://example.net/live\n");
        List<Station> entries=Station.parse(new BufferedReader(new StringReader(text.toString())));
        if(entries.size()!=cases.length)throw new AssertionError(entries.size());
        for(int i=0;i<cases.length;i++){
            Station s=entries.get(i);
            if(s.preferHls()!=(i==0||i==2||i==9))throw new AssertionError("HLS "+i);
            if(s.ambiguousHttp()!=(i==2||i==6))throw new AssertionError("Retry "+i);
            if(!cases[i].equals(s.url)||!"Live, TV".equals(s.group)||!"Title, news".equals(s.title))throw new AssertionError(i);
        }
        System.out.println("OK: "+entries.size()+" M3U entries, 6 filtered");
        String textGuide="#EXTM3U x-tvg-url=\"https://example.net/guide\"\n#EXTINF:-1 tvg-id=\"channel1\" tvg-logo=\"https://example.net/one.png\",One\nhttps://example.net/live\n";
        Station one=Station.parse(new BufferedReader(new StringReader(textGuide))).get(0);
        if(!one.logo.endsWith("one.png")||!one.guide.endsWith("guide"))throw new AssertionError();
        String xml="<tv><programme channel='channel1' start='20250101080000 +0800' stop='20250101083000 +0800'><title>First</title></programme>"
            +"<programme channel='channel1' start='20250101003000 +0000' stop='20250101010000 +0000'><title>Next</title></programme></tv>";
        long t=1735689600000L;
        if(!Freshness.fresh(t,t+Freshness.LIST-1,Freshness.LIST) ||
            Freshness.fresh(t,t+6*3600000L,Freshness.LIST) ||
            Freshness.fresh(t,t+7*86400000L,Freshness.LOGO) ||
            Freshness.fresh(t,t-1,Freshness.LOGO))throw new AssertionError("cache boundary");
        if(!Freshness.guideFresh(t,t+16*3600000L) || Freshness.guideFresh(t,t+17*3600000L))
            throw new AssertionError("daily EPG");
        String cdn="https://cdn.example.net/live?";
        if(Freshness.expiry(cdn+"expires=1735693200",t)!=t+3570000L ||
            Freshness.expiry(cdn+"exp=1735693200000",t)!=t+3570000L ||
            Freshness.expiry(cdn+"txTime="+Long.toHexString(t/1000+60),t)!=t+30000L ||
            Freshness.expiry(cdn+"exp=1234",t)!=0|| Freshness.expiry(cdn+"ts=1735693200",t)!=0 ||
            Freshness.expiry(cdn+"exp=1735689629",t)!=0)throw new AssertionError("expiry");
        Guide epg=Guide.parse(new ByteArrayInputStream(xml.getBytes("UTF-8")),t);
        if(!epg.current(one,t).title.equals("First")||epg.current(one,t).progress(t+900000)!=500
            ||epg.next(one,t)!=epg.current(one,t+1800000)||epg.current(one,t+3600000)!=null)throw new AssertionError();
        Map<String,Integer> ids=new HashMap<>();
        Station two=new Station("Two","News","http://example.net/");
        Station.number(Arrays.asList(one,two),ids);Station.number(Arrays.asList(two,one),ids);
        if(one.number!=1||two.number!=2)throw new AssertionError();
        for(int[] size:new int[][]{{1920,1080},{2048,1080},{2560,1440},{3840,2160}}){
            TvSize v=new TvSize(size[0],size[1]);
            if(v.panel>size[0]*0.65||v.panel-v.safeX-v.px(146)<v.px(290)
                ||2*v.safeY+v.px(56+25+7*56)>size[1])throw new AssertionError();
        }
        for(int[] size:new int[][]{{1080,1920,440},{1080,2400,440},{1220,2712,480},{1260,2800,480},{1440,2560,560},{1440,3200,560}}){
            float density=size[2]/160f;
            int height=size[1]-Math.round(72*density);
            int h=PhoneSize.preview(size[0],height,density);
            if(h>size[0]*9/16 || height-h<335*density)throw new AssertionError();
        }
        System.out.println("OK: XMLTV, schedule boundary, channel numbers, 4 TV and 6 phone layouts");
    }
}
