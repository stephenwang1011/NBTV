package cn.young.livetv;

import android.app.job.*;
import android.content.*;
import android.os.*;

public final class RefreshJob extends JobService {
    static final int ID=210;
    static void schedule(Context context,boolean enable){
        JobScheduler jobs=(JobScheduler)context.getSystemService(JOB_SCHEDULER_SERVICE);
        if(!enable){jobs.cancel(ID);return;}
        for(JobInfo existing:jobs.getAllPendingJobs())if(existing.getId()==ID)return;
        jobs.schedule(new JobInfo.Builder(ID,new ComponentName(context,RefreshJob.class))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPersisted(true).setPeriodic(Freshness.LIST).build());
    }
    private volatile JobParameters running;
    @Override public boolean onStartJob(JobParameters params){
        running=params;
        Sync.queue.execute(()->{
            boolean retry=false;
            try{
                String source=Vault.read(getSharedPreferences("local",MODE_PRIVATE).getString("source",""));
                if(running!=params || source.isEmpty())return;
                Sync sync=new Sync(this,source);
                java.util.List<Station> items=sync.cached();
                try{
                    java.util.List<Station> fresh=sync.update(false,!items.isEmpty());
                    if(fresh!=null)items=fresh;
                }catch(Exception ex){retry=true;}
                if(running==params&&!items.isEmpty()&&items.get(0).guide.startsWith("https://"))
                    sync.updateGuide(items.get(0).guide,false);
            }catch(Exception ignored){retry=true;}
            finally{if(running==params)jobFinished(params,retry);}
        });
        return true;
    }
    @Override public boolean onStopJob(JobParameters params){running=null;return true;}
}
