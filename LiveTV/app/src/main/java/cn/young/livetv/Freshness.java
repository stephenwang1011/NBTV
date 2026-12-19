package cn.young.livetv;

import java.util.*;
import java.net.URI;

final class Freshness {
    static final long HOUR=3600000L, LIST=6*HOUR, LOGO=168*HOUR, RETRY=15*60000L;
    static boolean fresh(long saved,long now,long duration){
        return saved>0 && now>=saved && now-saved<duration;
    }
    // Server's daily refresh starts at 00:10 China time.
    static boolean guideFresh(long saved,long now){
        long offset=8*HOUR-30*60000L;
        return fresh(saved,now,24*HOUR) && (saved+offset)/(24*HOUR)==(now+offset)/(24*HOUR);
    }
    static long expiry(String url,long now){
        try {
            URI uri=URI.create(url);
            if(!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost()==null ||
                    uri.getRawQuery()==null || uri.getUserInfo()!=null)return 0;
            long deadline=Long.MAX_VALUE;
            for(String arg:uri.getRawQuery().split("&")){
                String[] kv=arg.split("=",2);
                if(kv.length!=2)continue;
                String name=kv[0].toLowerCase(Locale.ROOT);
                long time;
                if(name.equals("txtime")||name.equals("wstime")){
                    if(!kv[1].matches("[a-fA-F0-9]{8}"))return 0;
                    time=Long.parseLong(kv[1],16)*1000L;
                }else if(name.equals("expire")||name.equals("expires")||name.equals("expires_at")
                        ||name.equals("expiry")||name.equals("exp")){
                    if(!kv[1].matches("[0-9]{10}([0-9]{3})?"))return 0;
                    time=Long.parseLong(kv[1])*(kv[1].length()==10?1000L:1L);
                }else continue;
                deadline=Math.min(deadline,time);
            }
            if(deadline==Long.MAX_VALUE || deadline<=now+30000L)return 0;
            return Math.min(deadline-30000L,now+LIST);
        }catch(IllegalArgumentException e){return 0;}
    }
}
