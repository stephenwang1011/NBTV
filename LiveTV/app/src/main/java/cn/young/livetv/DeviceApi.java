package cn.young.livetv;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.json.*;

final class DeviceApi {
    static String endpoint(String subscription,String operation) {
        if(subscription==null||!subscription.startsWith(Station.HOST+"/"))return "";
        String path=subscription.substring(Station.HOST.length()).split("\\?",2)[0];
        if(!path.matches("/(?:u/)?[a-zA-Z0-9_-]+/(interface\\.m3u|m3u)"))return "";
        return Station.HOST+path.substring(0,path.lastIndexOf('/'))+"/api/live/"+operation;
    }
    static String lineKey(String url)throws Exception{
        byte[] hash=MessageDigest.getInstance("SHA-256").digest(url.getBytes(StandardCharsets.UTF_8));
        StringBuilder key=new StringBuilder();
        for(int i=0;i<16;i++)key.append(String.format(java.util.Locale.ROOT,"%02x",hash[i]&255));
        return key.toString();
    }
    static JSONObject call(String address,JSONObject body)throws Exception {
        HttpURLConnection c=Artwork.open(address);
        try {
            c.setInstanceFollowRedirects(false);
            if(body!=null){
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type","application/json");
                try(OutputStream out=c.getOutputStream()){out.write(body.toString().getBytes(StandardCharsets.UTF_8));}
            }
            if(c.getResponseCode()!=200)throw new IOException();
            try(Reader input=new InputStreamReader(c.getInputStream(),StandardCharsets.UTF_8)){
                StringBuilder data=new StringBuilder();
                char[] buf=new char[4096];
                for(int n;(n=input.read(buf))!=-1;){
                    if(data.length()+n>1048576)throw new IOException();
                    data.append(buf,0,n);
                }
                return new JSONObject(data.toString());
            }
        }finally{c.disconnect();}
    }
}
