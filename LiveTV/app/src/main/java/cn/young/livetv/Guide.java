package cn.young.livetv;

import java.io.*;
import java.text.*;
import java.util.*;
import java.util.zip.GZIPInputStream;
import javax.xml.parsers.*;
import org.xml.sax.*;
import org.xml.sax.helpers.DefaultHandler;

final class Guide {
    static final class Show {
        final String title;
        final long start,end;
        Show(String title,long start,long end){this.title=title;this.start=start;this.end=end;}
        String time(){return new SimpleDateFormat("HH:mm",Locale.ROOT).format(new Date(start));}
        boolean live(long t){return start<=t && t<end;}
        int progress(long t){return (int)Math.max(0,Math.min(1000,(t-start)*1000/(end-start)));}
    }
    final Map<String,List<Show>> data=new HashMap<>();
    List<Show> programmes(Station s){
        if(s!=null)for(String key:new String[]{s.epg,s.alias,s.title})
            if(!key.isEmpty() && data.containsKey(key))return data.get(key);
        return Collections.emptyList();
    }
    Show current(Station s,long t){
        for(Show p:programmes(s))if(p.live(t))return p;
        return null;
    }
    Show next(Station s,long t){
        for(Show p:programmes(s))if(p.start>t)return p;
        return null;
    }
    static Guide parse(InputStream input,long now)throws Exception{
        Guide guide=new Guide();
        BufferedInputStream in=new BufferedInputStream(input);
        in.mark(2);
        boolean gzip=in.read()==31 && in.read()==139;
        in.reset();
        SAXParserFactory factory=SAXParserFactory.newInstance();
        factory.setFeature("http://xml.org/sax/features/external-general-entities",false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities",false);
        factory.newSAXParser().parse(gzip?new GZIPInputStream(in):in,new DefaultHandler(){
            final SimpleDateFormat dates=new SimpleDateFormat("yyyyMMddHHmmss Z",Locale.ROOT);
            String key;
            long from,to;
            StringBuilder value;
            boolean title;
            long date(String v){
                if(v==null)return 0;
                if(v.length()==14)v+=" +0000";
                Date d=dates.parse(v,new ParsePosition(0));
                return d==null?0:d.getTime();
            }
            @Override public InputSource resolveEntity(String p,String s){return new InputSource(new StringReader(""));}
            @Override public void startElement(String uri,String local,String tag,Attributes a){
                if(tag.equals("programme")){
                    key=a.getValue("channel");from=date(a.getValue("start"));to=date(a.getValue("stop"));
                    value=null;
                }
                if(tag.equals("title") && key!=null && value==null){value=new StringBuilder();title=true;}
            }
            @Override public void characters(char[] c,int start,int length){
                if(title && value.length()<500)value.append(c,start,length);
            }
            @Override public void endElement(String uri,String local,String tag){
                if(tag.equals("title"))title=false;
                if(!tag.equals("programme"))return;
                if(key!=null && value!=null && from>0 && to>from && to>now && from<now+86400000L){
                    List<Show> shows=guide.data.get(key);
                    if(shows==null){shows=new ArrayList<>();guide.data.put(key,shows);}
                    shows.add(new Show(value.toString().trim(),from,to));
                }
                key=null;
            }
        });
        for(List<Show> shows:guide.data.values())Collections.sort(shows,(a,b)->Long.compare(a.start,b.start));
        return guide;
    }
}
