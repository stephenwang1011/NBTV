package cn.young.livetv;

import android.app.*;
import android.os.*;
import android.content.*;
import android.content.pm.ActivityInfo;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import android.text.*;
import androidx.media3.common.*;
import androidx.media3.datasource.*;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.ui.PlayerView;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.JSONArray;
import org.json.JSONObject;

public class MainActivity extends Activity {
    static final boolean TV=BuildConfig.TV;
    static final String HOST=Station.HOST;
    static final int BG=0xff0b0d10, PANEL=0xff15181d, MINT=0xff35e0b1, INK=0xfff5f7fa, DIM=0xff929ba9;
    static final int MATCH=-1, WRAP=-2;
    final LiveSource.Routes routes=new LiveSource.Routes();
    long checkedAt, applied;
    boolean restoring, silent;
    final List<Station> shown=new ArrayList<>();
    List<Station> all=new ArrayList<>();
    Set<String> favorites;
    SharedPreferences prefs;
    ExoPlayer player;
    PlayerView screen;
    boolean triedAlternative;
    FrameLayout stage;
    LinearLayout header, browser, actions;
    TextView status, title, notice;
    TvSize tvSize;
    ListView list;
    Rows rows=new Rows();
    Station now;
    String category="全部", query="", subscription;
    boolean full,loading;
    int revision;
    int dp(int n){ if(TV)return tvSize.px(n);return Math.round(n*getResources().getDisplayMetrics().density); }
    LinearLayout box(boolean vertical){
        LinearLayout b=new LinearLayout(this);
        b.setOrientation(vertical?1:0);
        b.setGravity(Gravity.CENTER_VERTICAL);
        return b;
    }
    void add(LinearLayout parent,View child,int w,int h,float weight){
        parent.addView(child,new LinearLayout.LayoutParams(w,h,weight));
    }
    TextView label(String s,int size,int color){
        TextView t=new TextView(this);
        t.setSingleLine(); t.setEllipsize(TextUtils.TruncateAt.END);
        t.setGravity(Gravity.CENTER_VERTICAL); t.setTextColor(color);
        if(TV)t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,dp(size));else t.setTextSize(size); t.setText(s); t.setPadding(dp(10),0,dp(10),0);
        return t;
    }
    GradientDrawable fill(int color){
        GradientDrawable d=new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(6)); return d;
    }
    final Artwork art=new Artwork();
    final Handler ui=new Handler(Looper.getMainLooper());
    Guide guide=new Guide();
    final List<String> recent=new ArrayList<>(), categories=new ArrayList<>();
    final Map<String,Integer> numbers=new HashMap<>();
    FrameLayout root;
    LinearLayout home, tabs, controls, summary, pane;
    HorizontalScrollView rail;
    ListView groups;
    TextView info, following, overlayTitle, overlayInfo, resolution, bubble, empty;
    ImageButton save, saveFull;
    ProgressBar progress;
    boolean drawer;
    String digits="";
    long lastExit;
    static final int GOLD=0xffffbe55;
    void layer(FrameLayout parent,View v,int w,int h,int gravity){
        parent.addView(v,new FrameLayout.LayoutParams(w,h,gravity));
    }
    TextView heading(String s,int size){
        TextView t=label(s,size,INK);
        t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        return t;
    }
    ImageButton tool(LinearLayout bar,int icon,String desc,Runnable click){
        ImageButton button=new ImageButton(this);
        button.setImageResource(icon);button.setColorFilter(INK);
        button.setScaleType(ImageView.ScaleType.FIT_CENTER);
        button.setPadding(dp(12),dp(13),dp(12),dp(13));
        button.setContentDescription(desc);
        if(Build.VERSION.SDK_INT>=26)button.setTooltipText(desc);
        StateListDrawable bg=new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_pressed},fill(0xff206858));
        bg.addState(new int[]{android.R.attr.state_focused},fill(INK));
        bg.addState(new int[]{},fill(Color.TRANSPARENT));
        button.setBackground(bg);
        button.setPadding(dp(12),dp(13),dp(12),dp(13));
        button.setOnFocusChangeListener((v,f)->button.setColorFilter(f?BG:INK));
        button.setOnClickListener(v->click.run());
        add(bar,button,dp(46),dp(48),0);return button;
    }
    LinearLayout toolbar(){
        LinearLayout bar=box(false);bar.setPadding(dp(14),0,dp(6),0);
        ImageView mark=new ImageView(this);mark.setImageResource(R.drawable.icon);
        add(bar,mark,dp(33),dp(33),0);
        add(bar,heading("流光直播",20),0,MATCH,1);
        tool(bar,R.drawable.ic_search,"搜索",()->prompt(false));
        tool(bar,R.drawable.ic_refresh_cw,"更新频道",()->load(subscription));
        tool(bar,R.drawable.ic_settings,"设置",this::settings);
        return bar;
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        android.util.DisplayMetrics metrics=getResources().getDisplayMetrics();
        android.util.DisplayMetrics panelMetrics=new android.util.DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(panelMetrics);
        tvSize=new TvSize(panelMetrics.widthPixels,panelMetrics.heightPixels);
        prefs=getSharedPreferences("local",MODE_PRIVATE);
        favorites=new HashSet<>(prefs.getStringSet("stars",Collections.emptySet()));
        subscription=Vault.read(prefs.getString("source",""));
        for(int i=0;i<20;i++){
            String key=prefs.getString("recent"+i,"");
            if(!key.isEmpty())recent.add(key);
        }
        root=new FrameLayout(this);root.setBackgroundColor(BG);setContentView(root);
        home=box(true);layer(root,home,MATCH,MATCH,Gravity.TOP);
        header=toolbar();add(home,header,MATCH,dp(56),0);
        stage=new FrameLayout(this);stage.setBackgroundColor(Color.BLACK);
        add(home,stage,MATCH,previewHeight(),0);
        screen=new PlayerView(this);screen.setUseController(false);screen.setFocusable(false);
        screen.setKeepContentOnPlayerReset(true);
        layer(stage,screen,MATCH,MATCH,Gravity.CENTER);
        applyRatio();
        notice=label("",15,INK);notice.setGravity(Gravity.CENTER);notice.setBackground(fill(0xc021272e));
        layer(stage,notice,WRAP,dp(44),Gravity.CENTER);
        buildControls();
        bubble=heading("",20);bubble.setBackground(fill(0xdd1a2028));bubble.setVisibility(View.GONE);
        layer(stage,bubble,WRAP,dp(48),Gravity.CENTER);
        stage.setOnTouchListener(new Touch());
        summary=box(true);summary.setPadding(dp(8),dp(4),dp(8),dp(6));
        add(home,summary,MATCH,WRAP,0);
        actions=box(false);add(summary,actions,MATCH,dp(48),0);
        title=heading("未连接",19);add(actions,title,0,MATCH,1);
        save=tool(actions,R.drawable.ic_star,"收藏",()->favorite(now));
        tool(actions,R.drawable.ic_calendar_days,"节目单",this::schedule);
        tool(actions,R.drawable.ic_maximize,"全屏",this::toggle);
        info=label("",14,INK);following=label("",12,DIM);
        add(summary,info,MATCH,dp(22),0);
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        progress.setMax(1000);
        add(summary,progress,MATCH,dp(10),0);
        add(summary,following,MATCH,dp(22),0);
        summary.setOnClickListener(v->schedule());
        rail=new HorizontalScrollView(this);rail.setHorizontalScrollBarEnabled(false);
        tabs=box(false);tabs.setPadding(dp(8),0,dp(8),0);rail.addView(tabs);
        add(home,rail,MATCH,dp(48),0);
        browser=box(true);add(home,browser,MATCH,0,1);
        list=new ListView(this);list.setDivider(null);list.setAdapter(rows);
        list.setSelector(fill(Color.TRANSPARENT));list.setVerticalScrollBarEnabled(false);
        list.setOnItemClickListener((p,v,i,id)->choose(shown.get(i)));
        list.setOnItemLongClickListener((p,v,i,id)->{favorite(shown.get(i));return true;});
        add(browser,list,MATCH,0,1);
        empty=label("",15,DIM);empty.setGravity(Gravity.CENTER);
        add(browser,empty,MATCH,0,1);list.setEmptyView(empty);
        pane=box(true);pane.setBackgroundColor(0xf50d1015);
        layer(root,pane,TV?tvSize.panel:Math.min(dp(358),metrics.widthPixels),MATCH,Gravity.START);
        if(TV)pane.setPadding(tvSize.safeX,tvSize.safeY,0,tvSize.safeY);
        else {
            root.setOnApplyWindowInsetsListener((v,insets)->{
                if(Build.VERSION.SDK_INT>=28){
                    DisplayCutout cut=insets.getDisplayCutout();
                    int left=cut==null?0:cut.getSafeInsetLeft(),right=cut==null?0:cut.getSafeInsetRight();
                    controls.setPadding(dp(8)+left,dp(16),dp(8)+right,dp(4));
                    pane.setPadding(left,0,0,0);
                }
                return v.onApplyWindowInsets(insets);
            });
            root.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
                if(full||r==l||b==t)return;
                int h=PhoneSize.preview(r-l,b-t,metrics.density);
                if(stage.getLayoutParams().height!=h)stage.post(()->{
                    if(!full){ViewGroup.LayoutParams p=stage.getLayoutParams();p.height=h;stage.setLayoutParams(p);}
                });
            });
        }
        add(pane,toolbar(),MATCH,dp(56),0);
        LinearLayout columns=box(false);add(pane,columns,MATCH,0,1);
        groups=new ListView(this);groups.setDivider(null);
        groups.setBackgroundColor(0xff14191f);groups.setSelector(fill(Color.TRANSPARENT));
        groups.setOnItemClickListener((p,v,i,id)->{select(categories.get(i));if(!shown.isEmpty())list.requestFocus();});
        add(columns,groups,dp(TV?146:96),MATCH,0);

        pane.setVisibility(View.GONE);
        status=label("",12,DIM);add(browser,status,MATCH,dp(25),0);
        filter();
        if(TV)toggle();
        if(subscription.isEmpty()){message("连接直播服务");prompt(true);}else sync(subscription,false);
        ui.post(tick);
    }
    void buildControls(){
        controls=box(true);
        controls.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{0x00000000,0xe4090e14}));
        controls.setPadding(dp(TV?34:8),dp(16),dp(TV?34:8),dp(TV?28:4));
        if(TV)controls.setPadding(tvSize.safeX,dp(20),tvSize.safeX,tvSize.safeY);
        layer(stage,controls,MATCH,WRAP,Gravity.BOTTOM);
        LinearLayout line=box(false);add(controls,line,MATCH,dp(TV?44:34),0);
        overlayTitle=heading("",TV?27:18);add(line,overlayTitle,0,MATCH,1);
        resolution=label("",14,MINT);add(line,resolution,WRAP,MATCH,0);
        overlayInfo=label("",TV?17:13,INK);add(controls,overlayInfo,MATCH,dp(26),0);
        if(!TV){
            LinearLayout tools=box(false);tools.setGravity(Gravity.CENTER);
            add(controls,tools,MATCH,dp(48),0);
            tool(tools,R.drawable.ic_skip_back,"上一台",()->step(-1));
            saveFull=tool(tools,R.drawable.ic_star,"收藏",()->favorite(now));
            tool(tools,R.drawable.ic_skip_forward,"下一台",()->step(1));
            tool(tools,R.drawable.ic_list,"频道",()->panel(true));
            tool(tools,R.drawable.ic_settings,"设置",this::settings);
            tool(tools,R.drawable.ic_minimize,"切换全屏",this::toggle);
        }
        controls.setVisibility(View.GONE);
    }
    int previewHeight(){
        android.util.DisplayMetrics m=getResources().getDisplayMetrics();
        return PhoneSize.preview(m.widthPixels,m.heightPixels,m.density);
    }
    final Runnable hide=()->controls.setVisibility(View.GONE);
    void reveal(){
        render();controls.setVisibility(View.VISIBLE);
        controls.setAlpha(0);controls.animate().alpha(1).setDuration(160).start();
        ui.removeCallbacks(hide);ui.postDelayed(hide,3000);
    }
    void message(String s){
        notice.setText(s);notice.setVisibility(s.isEmpty()?View.GONE:View.VISIBLE);
    }
    void prompt(boolean setup){
        EditText input=new EditText(this);
        input.setSingleLine();
        input.setHint(setup?"访问密码或 HTTPS 订阅地址":"频道名称或分组");
        if(setup) {
            input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
            if(Build.VERSION.SDK_INT>=26)input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        }else input.setText(query);
        AlertDialog.Builder builder=new AlertDialog.Builder(this)
            .setTitle(setup?"连接流光直播":"搜索频道")
            .setView(input).setNegativeButton("取消",null)
            .setPositiveButton(setup?"连接":"搜索",(d,i)->{
                String value=input.getText().toString().trim();
                if(!setup){query=value; category="全部"; filter();return;}
                if(value.matches("[a-zA-Z0-9_-]+"))value=HOST+"/"+value+"/interface.m3u";
                if(!value.startsWith("https://")){toast("请输入访问密码或 HTTPS 地址");return;}
                load(value);
            });
        if(!setup)builder.setNeutralButton("清空",(d,i)->select("全部"));
        else if(!subscription.isEmpty())builder.setNeutralButton("断开连接",(d,i)->{
            revision++; loading=false; subscription=""; prefs.edit().remove("source").apply();
            RefreshJob.schedule(this,false);art.reset();routes.select("");applied=0;
            Sync.queue.execute(()->LocalStore.get(getApplicationContext()).purge());
            all=new ArrayList<>(); now=null; if(player!=null)player.clearMediaItems();
            categories.clear();buildTabs();guide=new Guide();render();hide.run();
            if(drawer)panel(false);select("全部");title.setText("未连接");message("连接直播服务");
        });
        if(setup&&subscription.isEmpty())builder.setNeutralButton("扫码配对",(d,i)->pair());
        builder.show();
    }
    final ExecutorService cloud=Executors.newSingleThreadExecutor();
    final Set<String> attempted=new HashSet<>();
    long started;
    boolean reported;
    int starRevision;
    volatile int pairing;
    void pair(){
        ImageView image=new ImageView(this);
        image.setAdjustViewBounds(true);
        image.setMaxHeight(dp(245));
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("正在获取配对码").setView(image)
                .setNegativeButton("取消",null).show();
        int id=++pairing;
        dialog.setOnDismissListener(d->pairing++);
        art.worker.execute(()->{
            try{
                JSONObject start=DeviceApi.call(HOST+"/api/pair/start",new JSONObject());
                byte[] png=android.util.Base64.decode(start.getString("qr").split(",",2)[1],android.util.Base64.DEFAULT);
                Bitmap qr=BitmapFactory.decodeByteArray(png,0,png.length);
                String code=start.getString("code");
                ui.post(()->{if(id==pairing){image.setImageBitmap(qr);dialog.setTitle("配对码  "+code+"  ·  3 分钟");}});
                JSONObject body=new JSONObject().put("code",code).put("secret",start.getString("secret"));
                for(int i=0;i<60;i++){
                    Thread.sleep(3000);
                    if(id!=pairing)return;
                    String token=DeviceApi.call(HOST+"/api/pair/poll",body).optString("token");
                    if(!token.isEmpty()){
                        ui.post(()->{if(id==pairing){dialog.dismiss();load(HOST+"/u/"+token+"/interface.m3u");}});
                        return;
                    }
                }
            }catch(Exception ignored){}
            ui.post(()->{if(id==pairing){dialog.dismiss();toast("配对未完成，请重试");prompt(true);}});
        });
    }
    void syncStars(String changed){
        String endpoint=DeviceApi.endpoint(subscription,"stars");
        if(endpoint.isEmpty())return;
        String scope=LocalStore.key("sync",endpoint);
        String pending=scope+"-pending";
        Set<String> edits=new HashSet<>(prefs.getStringSet(pending,Collections.emptySet()));
        if(changed!=null)edits.add(changed);
        else if(!prefs.getBoolean(scope,false)&&!prefs.contains("lastCloud"))edits.addAll(favorites);
        if(!edits.isEmpty())prefs.edit().putStringSet(pending,new HashSet<>(edits)).apply();
        int ticket=++starRevision;
        JSONArray add=new JSONArray(),remove=new JSONArray();
        for(String key:edits)(favorites.contains(key)?add:remove).put(key);
        cloud.execute(()->{
            try{
                JSONObject body=edits.isEmpty()?null:new JSONObject().put("add",add).put("remove",remove);
                JSONArray data=DeviceApi.call(endpoint,body).getJSONArray("stars");
                Set<String> result=new LinkedHashSet<>();
                for(int i=0;i<data.length();i++)result.add(data.getString(i));
                ui.post(()->{
                    if(ticket!=starRevision||isDestroyed()||!endpoint.equals(DeviceApi.endpoint(subscription,"stars")))return;
                    favorites=result;
                    prefs.edit().remove(pending).putStringSet("stars",new HashSet<>(result)).putBoolean(scope,true).putString("lastCloud",scope).apply();
                    render();filter();
                });
            }catch(Exception ignored){}
        });
    }
    void report(boolean ok){
        String endpoint=DeviceApi.endpoint(subscription,"report");
        if(endpoint.isEmpty()||now==null||player==null||(ok&&reported))return;
        reported=true;
        String url=now.url;
        VideoSize size=player.getVideoSize();
        long ms=SystemClock.elapsedRealtime()-started;
        cloud.execute(()->{
            try{
                DeviceApi.call(endpoint,new JSONObject().put("key",DeviceApi.lineKey(url)).put("ok",ok)
                        .put("ms",ms).put("resolution",size.width>0?size.width+"x"+size.height:""));
            }catch(Exception ignored){}
        });
    }
    void toast(String text){Toast.makeText(this,text,Toast.LENGTH_SHORT).show();}
    void load(String url){sync(url,true);}
    void sync(String url,boolean force){
        if(url.isEmpty()){prompt(true);return;}
        if(loading){if(force)toast("正在同步频道");return;}
        loading=true;
        checkedAt=SystemClock.elapsedRealtime();
        int ticket=++revision;
        boolean initial=all.isEmpty();
        silent=!force;
        long previous=applied;
        if(initial||force)status.setText("正在同步频道…");
        if(initial)message("正在读取频道…");
        Sync sync=new Sync(getApplicationContext(),url);
        Sync.queue.execute(()->{
            List<Station> local=sync.cached();
            try{
                String sealed=Vault.save(url);
                long stamp=sync.db.read(sync.key).stamp;
                if(!force && !local.isEmpty() && (initial || stamp!=previous)){
                    runOnUiThread(()->{
                        if(ticket!=revision)return;
                        restoring=true;applied=stamp;
                        accept(local,url,sealed,ticket);restoring=false;
                    });
                }
                if(!local.isEmpty() && !force)restoreGuide(local.get(0).guide,sync.db,ticket);
                List<Station> latest=null;
                boolean failed=false;
                try{latest=sync.update(force,!local.isEmpty());}
                catch(Exception unavailable){failed=true;}
                List<Station> data=latest!=null?latest:local;
                boolean changed=latest!=null;
                boolean unavailable=failed;
                long updated=sync.db.read(sync.key).stamp;
                runOnUiThread(()->{
                    if(ticket!=revision)return;
                    loading=false;
                    if(changed){
                        applied=updated;
                        accept(data,url,sealed,ticket);
                    }else if(unavailable){
                        status.setText(all.isEmpty()?"同步失败":"同步失败 · 保留上次列表");
                        if(all.isEmpty())message("未获取到频道");
                        if(force||all.isEmpty())toast("同步失败，请检查密码、服务状态或网络");
                    }
                });
                if(!data.isEmpty() && !(force&&failed)){
                    String address=data.get(0).guide;
                    if(force||local.isEmpty()||!address.equals(local.get(0).guide))restoreGuide(address,sync.db,ticket);
                    if(address.startsWith("https://")){
                        Guide refreshed=sync.updateGuide(address,force);
                        if(refreshed!=null)publishGuide(refreshed,ticket);
                    }
                }
            }catch(Exception ignored){
                runOnUiThread(()->{
                    if(ticket!=revision)return;
                    if(loading)status.setText("同步失败 · 请重试");
                    if(all.isEmpty())message("未获取到频道");
                    loading=false;
                });
            }
        });
    }
    void restoreGuide(String address,LocalStore db,int ticket){
        if(!address.isEmpty())publishGuide(db.guide(LocalStore.key("epg",address),System.currentTimeMillis()),ticket);
    }
    void publishGuide(Guide data,int ticket){
        runOnUiThread(()->{if(ticket==revision){guide=data;render();rows.notifyDataSetChanged();}});
    }
    void checkUpdates(){
        if(active&&!subscription.isEmpty()&&!loading && SystemClock.elapsedRealtime()-checkedAt>=Freshness.RETRY)
            sync(subscription,false);
    }
    final Runnable tick=new Runnable(){
        public void run(){checkUpdates();render();rows.notifyDataSetChanged();ui.postDelayed(this,30000);}
    };
    void render(){
        long time=System.currentTimeMillis();
        Guide.Show current=guide.current(now,time), next=guide.next(now,time);
        title.setText(now==null?"尚未连接":now.title);
        overlayTitle.setText(now==null?"流光直播":now.number+"   "+now.title);
        String live=current==null?"":current.time()+"  "+current.title;
        String later=next==null?"":"接下来   "+next.time()+"  "+next.title;
        info.setText(live);following.setText(later);
        info.setVisibility(current==null?View.GONE:View.VISIBLE);
        following.setVisibility(next==null?View.GONE:View.VISIBLE);
        progress.setVisibility(current==null?View.GONE:View.VISIBLE);
        if(current!=null)progress.setProgress(current.progress(time));
        overlayInfo.setText(current==null?(now==null?"":now.group):live+"     "+later);
        int tint=now!=null&&favorites.contains(now.id)?GOLD:INK;
        save.setColorFilter(tint);if(saveFull!=null)saveFull.setColorFilter(tint);
    }
    void schedule(){
        if(now==null){prompt(true);return;}
        List<String> lines=new ArrayList<>();
        long t=System.currentTimeMillis();
        for(Guide.Show p:guide.programmes(now)){
            if(p.end>t)lines.add((p.live(t)?"正在播  ":"")+p.time()+"    "+p.title);
        }
        AlertDialog.Builder b=new AlertDialog.Builder(this).setTitle(now.title);
        if(lines.isEmpty())b.setMessage("暂无节目单");else b.setItems(lines.toArray(new String[0]),null);
        b.setPositiveButton("关闭",null).show();
    }
    void applyRatio(){
        int ratio=prefs.getInt("ratio",0);
        screen.setResizeMode(new int[]{0,4,3}[ratio]);
    }
    void settings(){
        new AlertDialog.Builder(this).setTitle("快捷设置")
            .setItems(new String[]{"画面比例","节目单","重新播放","同步频道","订阅设置"},(d,i)->{
                switch(i){
                    case 0:new AlertDialog.Builder(this).setTitle("画面比例")
                        .setSingleChoiceItems(new String[]{"原始比例","裁剪铺满","拉伸铺满"},prefs.getInt("ratio",0),
                            (a,k)->{prefs.edit().putInt("ratio",k).apply();applyRatio();a.dismiss();}).show();break;
                    case 1:schedule();break;
                    case 2:if(now!=null)choose(now);else load(subscription);break;
                    case 3:load(subscription);break;
                    case 4:prompt(true);break;
                }
            }).show();
    }
    void accept(List<Station> items,String url,String sealed,int ticket){
        boolean same=url.equals(subscription);
        boolean keepPosition=same && silent && !all.isEmpty();
        int first=list.getFirstVisiblePosition(), selectedRow=list.getSelectedItemPosition();
        int anchor=selectedRow>=0?selectedRow:first;
        Station visible=keepPosition&&anchor>=0&&anchor<shown.size()?shown.get(anchor):null;
        View row=list.getChildAt(anchor-first);
        int top=row==null?0:row.getTop();
        if(!restoring)loading=false;
        if(!same)art.reset();
        subscription=url;all=items;
        syncStars(null);
        if(!sealed.isEmpty())RefreshJob.schedule(this,true);
        SharedPreferences.Editor edit=prefs.edit().putString("source",sealed);
        if(!same)guide=new Guide();
        numbers.clear();
        SharedPreferences db=getSharedPreferences("numbers",MODE_PRIVATE);
        if(same)for(Map.Entry<String,?> e:db.getAll().entrySet())numbers.put(e.getKey(),(Integer)e.getValue());
        Station.number(items,numbers);
        SharedPreferences.Editor serial=db.edit().clear();
        for(Map.Entry<String,Integer> e:numbers.entrySet())serial.putInt(e.getKey(),e.getValue());
        serial.apply();edit.apply();
        String last=now==null?prefs.getString("last",""):now.id;
        Station selected=null;
        Set<String> names=new LinkedHashSet<>(Arrays.asList("全部","收藏","最近"));
        for(Station s:all){
            names.add(s.group);
            if(selected==null && last.equals(s.id))selected=s;
        }
        categories.clear();categories.addAll(names);
        if(!same || !names.contains(category)){category="全部";query="";}
        buildTabs();
        if(same && selected!=null && now!=null && player!=null && player.getPlayerError()==null){
            now=selected;render();if(!silent)toast("已同步 "+all.size()+" 个频道");
        }else play(selected!=null?selected:all.get(0));
        filter();
        if(visible!=null)for(int i=0;i<shown.size();i++){
            if(shown.get(i).id.equals(visible.id)){list.setSelectionFromTop(i,top);break;}
        }

    }
    void buildTabs(){
        tabs.removeAllViews();
        if(!TV)for(String name:categories){
            TextView tab=heading(name,15);
            tab.setOnClickListener(v->select(name));
            add(tabs,tab,WRAP,dp(48),0);
        }
        groups.setAdapter(new BaseAdapter(){
            public int getCount(){return categories.size();}
            public String getItem(int i){return categories.get(i);}
            public long getItemId(int i){return i;}
            public View getView(int i,View row,ViewGroup parent){
                TextView t=heading(getItem(i),TV?17:14);
                t.setLayoutParams(new AbsListView.LayoutParams(MATCH,dp(46)));
                t.setTextColor(rowColor(getItem(i).equals(category)?MINT:INK));
                t.setBackground(rowBackground(false));return t;
            }
        });
    }
    void select(String s){query="";category=s;filter();}
    void filter(){
        shown.clear();
        for(Station s:all){
            boolean keep=category.equals("全部") || (category.equals("收藏")?favorites.contains(s.id):
                category.equals("最近")?recent.contains(s.id):category.equals(s.group));
            if(keep && (s.title+" "+s.group).toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT)))shown.add(s);
        }
        if(category.equals("最近"))Collections.sort(shown,(a,b)->recent.indexOf(a.id)-recent.indexOf(b.id));
        for(int i=0;i<tabs.getChildCount();i++){
            TextView tab=(TextView)tabs.getChildAt(i);
            boolean selected=tab.getText().equals(category);
            tab.setTextColor(selected?MINT:DIM);
            tab.setBackground(selected?new android.graphics.drawable.InsetDrawable(
                new ColorDrawable(MINT),dp(10),dp(45),dp(10),0):null);
            tab.setPadding(dp(10),0,dp(10),0);
            if(selected)rail.smoothScrollTo(Math.max(0,tab.getLeft()-dp(28)),0);
        }
        empty.setText(all.isEmpty()?"暂无频道":category.equals("收藏")?"还没有收藏":"暂无匹配的频道");
        status.setText((query.isEmpty()?category:"搜索 · "+query)+"    "+shown.size()+" 台");
        if(groups.getAdapter()!=null)((BaseAdapter)groups.getAdapter()).notifyDataSetChanged();
        rows.notifyDataSetChanged();list.setSelection(Math.max(0,shown.indexOf(now)));
    }
    void favorite(Station s){
        if(s==null)return;
        if(!favorites.add(s.id))favorites.remove(s.id);
        prefs.edit().putStringSet("stars",new HashSet<>(favorites)).apply();
        syncStars(s.id);
        feedback(favorites.contains(s.id)?"已收藏":"已取消收藏");
        render();if(category.equals("收藏"))filter();else rows.notifyDataSetChanged();
    }
    void remember(){
        if(now==null)return;
        recent.remove(now.id);recent.add(0,now.id);
        if(recent.size()>20)recent.remove(20);
        SharedPreferences.Editor edit=prefs.edit().putString("last",now.id);
        for(int i=0;i<recent.size();i++)edit.putString("recent"+i,recent.get(i));
        edit.apply();
    }
    android.content.res.ColorStateList rowColor(int color){
        return new android.content.res.ColorStateList(new int[][]{{android.R.attr.state_selected},{}},new int[]{BG,color});
    }
    Drawable rowBackground(boolean activeRow){
        StateListDrawable bg=new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_selected},fill(INK));
        bg.addState(new int[]{android.R.attr.state_pressed},fill(0xff354542));
        bg.addState(new int[]{},fill(activeRow?0xff122c28:0));return bg;
    }
    class Rows extends BaseAdapter {
        public int getCount(){return shown.size();}
        public Station getItem(int i){return shown.get(i);}
        public long getItemId(int i){return i;}
        public View getView(int i,View row,ViewGroup parent){
            if(row==null){
                LinearLayout line=box(false);
                line.setLayoutParams(new AbsListView.LayoutParams(MATCH,dp(TV?56:64)));
                TextView number=label("",TV?14:12,DIM);number.setPadding(0,0,0,0);number.setGravity(Gravity.CENTER);
                add(line,number,dp(44),MATCH,0);
                ImageView logo=new ImageView(MainActivity.this);
                logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
                add(line,logo,dp(39),dp(32),0);
                LinearLayout detail=box(true);
                add(detail,heading("",TV?18:16),MATCH,dp(26),0);
                add(detail,label("",TV?13:12,DIM),MATCH,dp(20),0);
                add(line,detail,0,MATCH,1);
                ImageView star=new ImageView(MainActivity.this);
                star.setImageResource(R.drawable.ic_star);star.setColorFilter(GOLD);
                add(line,star,dp(32),dp(20),0);row=line;
            }
            LinearLayout line=(LinearLayout)row;
            Station s=getItem(i);boolean selected=s==now;
            line.setBackground(rowBackground(selected));
            TextView num=(TextView)line.getChildAt(0);
            num.setText(String.format(Locale.ROOT,"%03d",s.number));
            num.setTextColor(rowColor(selected?MINT:DIM));
            ImageView logo=(ImageView)line.getChildAt(1);
            art.bind(logo,s.logo);
            logo.setVisibility(s.logo.isEmpty()?View.GONE:View.VISIBLE);
            LinearLayout detail=(LinearLayout)line.getChildAt(2);
            TextView name=(TextView)detail.getChildAt(0), sub=(TextView)detail.getChildAt(1);
            name.setText(s.title);name.setTextColor(rowColor(selected?MINT:INK));
            Guide.Show p=guide.current(s,System.currentTimeMillis());
            sub.setText((selected?"正在播放   ":"")+(p==null?s.group:p.title));
            sub.setTextColor(rowColor(DIM));
            line.getChildAt(3).setVisibility(favorites.contains(s.id)?View.VISIBLE:View.INVISIBLE);
            return row;
        }
    }
    boolean active;
    void play(Station s){
        attempted.clear();
        playLine(s);
    }
    void playLine(Station s){
        attempted.add(s.url);
        started=SystemClock.elapsedRealtime();reported=false;
        now=s;resolution.setText("");render();if(full)reveal();
        rows.notifyDataSetChanged();
        if(!active)return;
        triedAlternative=false;
        routes.select(s.url);
        if(player==null){
            DefaultHttpDataSource.Factory http=new DefaultHttpDataSource.Factory()
                .setUserAgent(TV?"YoungLiveTV/2.2 (Android TV)":"YoungLive/2.2 (Android)").setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(16000).setReadTimeoutMs(20000);
            player=new ExoPlayer.Builder(this,new androidx.media3.exoplayer.DefaultRenderersFactory(this)
                .setEnableDecoderFallback(true)).setMediaSourceFactory(new DefaultMediaSourceFactory(new DefaultDataSource.Factory(this,()->new LiveSource(LocalStore.get(this),http.createDataSource(),routes)))).build();
            player.setAudioAttributes(androidx.media3.common.AudioAttributes.DEFAULT,true);
            player.setHandleAudioBecomingNoisy(true);
            screen.setPlayer(player);
            player.addListener(new Player.Listener(){
                @Override public void onPlaybackStateChanged(int state){
                    if(state==Player.STATE_READY){
                        report(true);
                        message("");
                        remember();
                    }else if(state==Player.STATE_ENDED)message("直播已结束");
                    else if(state==Player.STATE_BUFFERING && now!=null)message("正在加载 · "+now.title);
                }
                @Override public void onVideoSizeChanged(VideoSize size){
                    resolution.setText(size.height>0?size.width+" × "+size.height:"");
                }
                @Override public void onPlayerError(PlaybackException e){
                    Station failed=now;
                    if(routes.used&&!routes.bypass&&failed!=null){
                        routes.bypass=true;
                        Sync.queue.execute(()->LocalStore.get(MainActivity.this).remove(LocalStore.key("route",failed.url)));
                        screen.post(()->{if(player!=null&&now==failed&&player.getPlayerError()==e)startStream(failed,failed.preferHls());});
                        return;
                    }
                    boolean parsing=e.errorCode==PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED
                            || e.errorCode==PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED;
                    if(parsing && !triedAlternative && failed!=null && failed.ambiguousHttp()){
                        triedAlternative=true;
                        screen.post(()->{
                            if(player!=null && now==failed && player.getPlayerError()==e)
                                startStream(failed,!failed.preferHls());
                        });
                        return;
                    }
                    report(false);
                    for(Station alt:all)if(failed!=null&&alt.id.equals(failed.id)&&!attempted.contains(alt.url)){
                        screen.post(()->{if(player!=null&&now==failed&&player.getPlayerError()==e)playLine(alt);});
                        return;
                    }
                    if(e.errorCode==PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED){
                        message("设备不支持此频道的编码");
                    }else message("暂时无法播放，可重试或换台");
                }
                @Override public void onIsPlayingChanged(boolean playing){screen.setKeepScreenOn(playing);}
            });
        }
        startStream(s,s.preferHls());
    }
    void startStream(Station s,boolean hls){
        MediaItem.Builder item=new MediaItem.Builder().setUri(s.url);
        if(hls)item.setMimeType(MimeTypes.APPLICATION_M3U8);
        player.setMediaItem(item.build());player.prepare();player.play();
    }
    void choose(Station s){
        if(drawer)panel(false);
        play(s);
    }
    void step(int delta){
        List<Station> pool=shown.isEmpty()?all:shown;
        if(pool.isEmpty())return;
        int index=pool.indexOf(now);
        int target=index<0?(delta>0?0:pool.size()-1):(index+pool.size()+delta)%pool.size();
        choose(pool.get(target));
        if(!full)list.setSelection(target);
    }
    void panel(boolean open){
        if(!full)toggle();
        if(open==drawer)return;
        drawer=open;

        LinearLayout columns=(LinearLayout)pane.getChildAt(1);
        if(open){
            ui.removeCallbacks(hide);hide.run();
            home.removeView(browser);browser.setVisibility(View.VISIBLE);add(columns,browser,0,MATCH,1);
            pane.setVisibility(View.VISIBLE);
            pane.setTranslationX(-dp(36));pane.setAlpha(0);
            pane.animate().alpha(1).translationX(0).setDuration(180).start();
            groups.setSelection(Math.max(0,categories.indexOf(category)));
            if(shown.isEmpty())groups.requestFocus();
            else{list.requestFocus();list.setSelection(Math.max(0,shown.indexOf(now)));}
        }else{
            pane.setVisibility(View.GONE);
            columns.removeView(browser);add(home,browser,MATCH,0,1);browser.setVisibility(View.GONE);
        }

    }
    void toggle(){
        if(drawer)panel(false);
        full=!full;
        for(View v:new View[]{browser,header,summary,rail})v.setVisibility(full?View.GONE:View.VISIBLE);
        LinearLayout.LayoutParams p=(LinearLayout.LayoutParams)stage.getLayoutParams();
        p.height=full?MATCH:previewHeight();stage.setLayoutParams(p);
        if(!TV)setRequestedOrientation(full?ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE:ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        getWindow().getDecorView().setSystemUiVisibility(full?5894:0);
        if(now!=null)reveal();
    }
    @Override public void onConfigurationChanged(android.content.res.Configuration c){
        super.onConfigurationChanged(c);
        if(!TV&&!full){ViewGroup.LayoutParams p=stage.getLayoutParams();p.height=previewHeight();stage.setLayoutParams(p);}
        if(!TV){
            ViewGroup.LayoutParams p=pane.getLayoutParams();
            p.width=Math.min(dp(358),getResources().getDisplayMetrics().widthPixels);
            pane.setLayoutParams(p);
        }
    }
    final Runnable dismissFeedback=()->bubble.setVisibility(View.GONE);
    void feedback(String text){
        if(drawer){toast(text);return;}
        bubble.setText(text);bubble.setVisibility(View.VISIBLE);
        ui.removeCallbacks(dismissFeedback);ui.postDelayed(dismissFeedback,1100);
    }
    class Touch extends GestureDetector.SimpleOnGestureListener implements View.OnTouchListener{
        final GestureDetector detector=new GestureDetector(MainActivity.this,this);
        final android.media.AudioManager audio=(android.media.AudioManager)getSystemService(AUDIO_SERVICE);
        final int music=android.media.AudioManager.STREAM_MUSIC;
        float initial;int volume,axis;
        public boolean onTouch(View v,MotionEvent e){
            if(drawer){if(e.getAction()==MotionEvent.ACTION_UP)panel(false);return true;}
            return detector.onTouchEvent(e);
        }
        @Override public boolean onDown(MotionEvent e){
            axis=0;volume=audio.getStreamVolume(music);
            initial=getWindow().getAttributes().screenBrightness;
            if(initial<0)initial=android.provider.Settings.System.getInt(getContentResolver(),"screen_brightness",128)/255f;
            return true;
        }
        @Override public boolean onSingleTapConfirmed(MotionEvent e){
            if(now==null)prompt(true);
            else if(TV)panel(true);
            else if(controls.isShown())hide.run();else reveal();
            return true;
        }
        @Override public boolean onDoubleTap(MotionEvent e){if(!TV)toggle();return true;}
        @Override public boolean onScroll(MotionEvent a,MotionEvent b,float x,float y){
            if(a==null||TV)return false;
            float dx=b.getX()-a.getX(),dy=a.getY()-b.getY();
            if(axis==0 && Math.max(Math.abs(dx),Math.abs(dy))>dp(12))
                axis=Math.abs(dx)>Math.abs(dy)?1:2;
            if(axis==1 && Math.abs(dx)>dp(65)){axis=3;step(dx<0?1:-1);}
            if(axis==2){
                float fraction=dy/stage.getHeight();
                if(a.getX()<stage.getWidth()/2f){
                    WindowManager.LayoutParams p=getWindow().getAttributes();
                    p.screenBrightness=Math.min(1,Math.max(.04f,initial+fraction));getWindow().setAttributes(p);
                    feedback("亮度  "+Math.round(100*p.screenBrightness)+"%");
                }else{
                    int max=audio.getStreamMaxVolume(music);
                    int value=Math.max(0,Math.min(max,volume+Math.round(fraction*max)));
                    try{audio.setStreamVolume(music,value,0);feedback("音量  "+value+" / "+max);}
                    catch(SecurityException ignored){feedback("系统限制音量调节");}
                }
            }
            return true;
        }
    }
    @Override public void onBackPressed(){
        if(drawer)panel(false);
        else if(!TV&&full)toggle();
        else if(TV && SystemClock.elapsedRealtime()-lastExit>2200){
            lastExit=SystemClock.elapsedRealtime();feedback("再按一次返回退出");
        }else super.onBackPressed();
    }
    final Runnable jump=()->{
        String key=digits;digits="";
        for(Station s:all)if(String.valueOf(s.number).equals(key.replaceFirst("^0+",""))){
            select("全部");choose(s);dismissFeedback.run();return;
        }
        feedback("没有这个频道");
    };
    boolean held;
    @Override public boolean dispatchKeyEvent(KeyEvent e){
        if(!TV)return super.dispatchKeyEvent(e);
        int k=e.getKeyCode();
        boolean down=e.getAction()==KeyEvent.ACTION_DOWN,first=down&&e.getRepeatCount()==0;
        if(k==KeyEvent.KEYCODE_MENU){if(first)settings();return true;}
        if(k>=7&&k<=16){
            if(first){if(digits.length()>=5)digits="";digits+=k-7;feedback(digits);
                ui.removeCallbacks(jump);ui.postDelayed(jump,1050);}
            return true;
        }
        if(k==23||k==66){
            if(drawer&&!list.hasFocus()&&digits.isEmpty())return super.dispatchKeyEvent(e);
            if(first)held=false;
            if(down && e.getRepeatCount()>0 && !held && e.getEventTime()-e.getDownTime()>=450){
                held=true;favorite(drawer?(Station)list.getSelectedItem():now);
            }
            if(!down && !held && !e.isCanceled()){
                if(!digits.isEmpty()){ui.removeCallbacks(jump);jump.run();}
                else if(drawer){Station s=(Station)list.getSelectedItem();if(s!=null)choose(s);}
                else if(subscription.isEmpty())prompt(true);else panel(true);
            }
            return true;
        }
        if(drawer){
            if(k==21&&list.hasFocus()){if(first)groups.requestFocus();return true;}
            if(k==22&&groups.hasFocus()){
                if(first&&groups.getSelectedItem()!=null){select((String)groups.getSelectedItem());if(!shown.isEmpty())list.requestFocus();}
                return true;
            }
            if(k==19 && first && ((list.hasFocus()&&list.getSelectedItemPosition()==0)||
                    (groups.hasFocus()&&groups.getSelectedItemPosition()==0))){
                ((LinearLayout)pane.getChildAt(0)).getChildAt(4).requestFocus();return true;
            }
            if(k==20&&first&&!list.hasFocus()&&!groups.hasFocus()){groups.requestFocus();return true;}
        }else{
            if(k==21){if(first){panel(true);groups.requestFocus();}return true;}
            if(k==22){if(first)schedule();return true;}
            if(k==19||k==20){if(first)step(k==19?-1:1);return true;}
        }
        if(k==166||k==167){if(first)step(k==166?-1:1);return true;}
        return super.dispatchKeyEvent(e);
    }
    @Override protected void onStart(){super.onStart();active=true;checkUpdates();if(now!=null){syncStars(null);play(now);}}
    @Override protected void onStop(){
        active=false;
        if(player!=null){screen.setPlayer(null);player.release();player=null;}
        super.onStop();
    }
    @Override protected void onDestroy(){revision++;pairing++;ui.removeCallbacksAndMessages(null);art.worker.shutdownNow();cloud.shutdownNow();super.onDestroy();}
}
