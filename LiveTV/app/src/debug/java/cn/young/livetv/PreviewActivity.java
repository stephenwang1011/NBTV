package cn.young.livetv;
import java.util.*;
import java.io.*;
import android.os.*;
public class PreviewActivity extends MainActivity {
    @Override void prompt(boolean setup){if(!setup)super.prompt(false);}
    @Override void load(String url){}
    @Override void play(Station s){
        if(getIntent().getBooleanExtra("video",false)){
            super.play(s);
            if(player!=null)player.setRepeatMode(androidx.media3.common.Player.REPEAT_MODE_ONE);
        }else{now=s;render();rows.notifyDataSetChanged();message("");if(full)reveal();}
    }
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        List<Station> samples=new ArrayList<>();
        String[] names={"综合","财经","综艺","中文国际","体育","电影","国防军事","电视剧","纪录","科教","戏曲","社会与法"};
        for(int i=0;i<names.length;i++){
            Station s=new Station("CCTV-"+(i+1)+" "+names[i],i<9?"央视频道":"精选","asset:///announcement.mp4");
            samples.add(s);
        }
        accept(samples,"https://example.org/","",revision);
        long time=System.currentTimeMillis();
        String[] programmes={"人与自然","经济信息联播","星光大道","中国新闻","体育新闻","电影频道"};
        for(int n=0;n<programmes.length;n++)guide.data.put(samples.get(n).title,Arrays.asList(
            new Guide.Show(programmes[n],time-1500000,time+1800000),new Guide.Show("新闻联播",time+1800000,time+3600000)));
        render();
        if(BuildConfig.TV)ui.postDelayed(()->panel(true),500);
    }
}
