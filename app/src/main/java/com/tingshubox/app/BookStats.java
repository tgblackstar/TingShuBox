package com.tingshubox.app;

import java.time.*;
import java.util.*;
import java.util.regex.Pattern;
import org.json.*;

/** Statistics for one source album. Absent measurements are distinct from zero. */
final class BookStats {
    static final int FINISHED=1, ONGOING=2;
    static final String[] ORDER={"综合排序","播放最多","最近更新","最新发布"};
    static final String[] STATE={"全部状态","已完结","连载中"};
    static final String[] BADGE={"","已完结","连载中"};
    private static final Pattern COMPLETE=Pattern.compile("已完结|全书完|全文完|全剧终|全本完|大结局|完播|完本|完结|全集|全[0-9]+[集回]");
    private static final Pattern RUNNING=Pattern.compile("连载中|持续更新|正在连载|更新中|未完结|尚未完|未完待续|连载至");
    long plays=-1;
    String first="",last="",end="";
    int total,official;
    long checked;

    BookStats(){}
    BookStats(JSONObject obj){
        if(obj==null)return;
        plays=obj.optLong("plays",-1);
        first=obj.optString("first"); last=obj.optString("last");end=obj.optString("end");
        total=obj.optInt("total");official=obj.optInt("official");checked=obj.optLong("checked");
    }
    JSONObject json(){
        JSONObject obj=new JSONObject();
        try{
            obj.put("plays",plays).put("first",first).put("last",last).put("end",end)
               .put("total",total).put("official",official).put("checked",checked);
        }catch(JSONException ignored){}
        return obj;
    }
    void collect(List<Track> tracks){
        if(tracks.isEmpty())return;
        long sum=0;
        boolean complete=true;
        first=last="";
        for(Track t:tracks){
            if(t.playCount<0)complete=false;else sum+=t.playCount;
            if(!t.created.isEmpty()){
                if(first.isEmpty()||first.compareTo(t.created)>0)first=t.created;
                if(last.compareTo(t.created)<0)last=t.created;
            }
        }
        if(complete)plays=sum;
        end=tracks.get(tracks.size()-1).title;
        total=tracks.size();checked=System.currentTimeMillis();
    }
    int state(Book b){
        if(b.siteState==FINISHED||b.siteState==ONGOING)return b.siteState;
        if(official==FINISHED||official==ONGOING)return official;
        String terminal=total==b.count?end:"";
        if(RUNNING.matcher(terminal).find())return ONGOING;
        if(COMPLETE.matcher(terminal).find()&&!terminal.contains("非大结局"))return FINISHED;
        if(RUNNING.matcher(b.title).find())return ONGOING;
        if(COMPLETE.matcher(b.title).find()&&!b.title.contains("非完整")&&!b.title.contains("未完"))return FINISHED;
        if(b.count==total && !first.isEmpty() && !last.isEmpty()){
            try{
                LocalDate latest=LocalDate.parse(last.substring(0,10));
                LocalDate day=LocalDate.now(ZoneId.of("Asia/Shanghai"));
                if(!latest.isAfter(day) && !latest.isBefore(day.minusDays(7)))return ONGOING;
            }catch(RuntimeException ignored){}
            return FINISHED;
        }
        return ONGOING;
    }
    boolean statusMeasured(Book b){
        if(official==FINISHED||official==ONGOING)return true;
        String terminal=total==b.count?end:"";
        if(RUNNING.matcher(terminal).find()||COMPLETE.matcher(terminal).find())return true;
        if(RUNNING.matcher(b.title).find()||COMPLETE.matcher(b.title).find())return true;
        return b.count==total&&!first.isEmpty()&&!last.isEmpty();
    }
    boolean matches(Book b,int filter){
        return filter==0 || state(b)==filter;
    }
    boolean measured(int sort){
        return sort==1?plays>=0:sort==2?!last.isEmpty():sort==3?!first.isEmpty():true;
    }
    String metric(int sort){
        if(!measured(sort))return "";
        if(sort==1)return plays+" 次播放";
        if(sort==2||sort==3){
            String date=sort==2?last:first;
            return date.substring(0,Math.min(10,date.length()))+(sort==2?" 更新":" 收录");
        }
        return "";
    }
    static List<Book> filter(List<Book> rows,Map<String,BookStats> stats,int order,int state){
        List<Book> out=new ArrayList<>();
        for(Book b:rows)if(stats.get(b.id).matches(b,state))out.add(b);
        if(order!=0)out.sort((a,b)->{
            BookStats x=stats.get(a.id),y=stats.get(b.id);
            if(order==1)return Long.compare(y.plays,x.plays);
            return order==2?y.last.compareTo(x.last):y.first.compareTo(x.first);
        });
        return out;
    }
}
