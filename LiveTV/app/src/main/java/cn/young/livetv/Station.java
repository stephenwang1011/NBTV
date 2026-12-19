package cn.young.livetv;

import java.io.*;
import java.util.*;
import java.util.regex.*;

final class Station {
    static final String HOST="https://young3000-iptv-service.ms.show";
    final String title, group, url, id;
    String logo="", epg="", guide="", alias="";
    int number;
    static String attr(String line,String key) {
        int start=line.indexOf(key+"=\"");
        if(start<0)return "";
        start+=key.length()+2;
        int end=line.indexOf('"',start);
        return end<0?"":line.substring(start,end).trim();
    }
    static void number(List<Station> items,Map<String,Integer> ids) {
        int n=ids.isEmpty()?0:Collections.max(ids.values());
        for(Station s:items) {
            if(!ids.containsKey(s.id))ids.put(s.id,++n);
            s.number=ids.get(s.id);
        }
    }
    private static final Pattern GROUP = Pattern.compile("group-title=\"([^\"]*)\"", Pattern.CASE_INSENSITIVE);
    Station(String name,String category,String link) {
        title=name; group=category.isEmpty()?"其他":category; url=link;
        id=group+"\n"+title;
    }
    private String fileName(){
        String path=url.split("[?#]",2)[0];
        return path.substring(path.lastIndexOf('/')+1).toLowerCase(Locale.ROOT);
    }
    boolean ambiguousHttp(){
        return url.matches("(?i)^https?://.+") && !fileName().contains(".");
    }
    boolean preferHls(){
        return fileName().endsWith(".m3u8") || (url.startsWith(HOST+"/") && ambiguousHttp());
    }
    static List<Station> parse(BufferedReader input) throws IOException {
        List<Station> out=new ArrayList<>();
        String name=null, group="", line, meta="", guide="";
        while ((line=input.readLine())!=null) {
            line=line.trim();
            if(line.startsWith("#EXTM3U")){
                guide=attr(line,"x-tvg-url");
                if(guide.isEmpty())guide=attr(line,"url-tvg");
            }
            if (line.startsWith("#EXTINF:")) {
                meta=line;
                boolean quoted=false;
                name=null;
                for(int i=8;i<line.length();i++) {
                    if(line.charAt(i)=='"') quoted=!quoted;
                    if(!quoted && line.charAt(i)==',') {
                        name=line.substring(i+1).trim();
                        break;
                    }
                }
                Matcher m=GROUP.matcher(line);
                group=m.find()?m.group(1).trim():"";
            } else if(!line.isEmpty() && !line.startsWith("#") && name!=null) {
                if(!name.isEmpty() && line.matches("(?i)^(https?|rtsp|udp)://.+")
                        && !(line.startsWith(HOST+"/") &&
                            (line.contains("/assets/") || line.contains("/proxy/"))))
                {
                    Station s=new Station(name,group,line);
                    s.logo=attr(meta,"tvg-logo");s.epg=attr(meta,"tvg-id");
                    s.alias=attr(meta,"tvg-name");s.guide=guide;
                    out.add(s);
                }
                name=null;
            }
        }
        return out;
    }
}
