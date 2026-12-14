package com.tingshubox.app;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.*;

/** Discovery lists only. Library, download and playback identity always use the album ID. */
final class Discovery {
    private static final Pattern BADGE=Pattern.compile(
        "【(?:非完整版|不完整版|完整版|完结|全集|精品|限免|高清版|超清版|无删减版|音质修复版)】"
        +"|\\((?:非完整版|不完整版|完整版|完结|全集|高清版|音质修复版|[0-9]+[集回])\\)");
    private static final Pattern PART=Pattern.compile(
        "(?:第[一二三四五六七八九十百0-9]+[季部卷辑]|[上中下][部册卷])");
    private static final Pattern PLATFORM=Pattern.compile(
        "(?:[,、/ ]+)(?:喜马拉雅(?:FM)?|阅文集团|懒人听书|蜻蜓FM|番茄畅听)$",Pattern.CASE_INSENSITIVE);
    private static final Pattern DECORATION=Pattern.compile("[《》\\s\\p{Z}]+");
    private static final Pattern SEPARATOR=Pattern.compile("[|丨]");
    private static final Pattern INCOMPLETE=Pattern.compile("非完整版|不完整版|未完整版|残缺版|试听版|节选版");

    static String genre(Book b){
        if(Topics.isStory(b))return "评书";
        String explicit=b.genre.trim();
        if(!explicit.isEmpty())return explicit;
        for(Topics.Topic t:Topics.ALL)if(!t.storytelling)
            for(String word:t.terms)if(b.title.contains(word))return t.label;
        return "未分类";
    }
    static boolean onHome(Book b,int channel){
        if(!b.available())return false;
        String label=genre(b);
        return !label.equals("未分类") && !label.equals("未知") && !label.equals("暂无分类")
                && (channel==4)==label.equals("评书");
    }

    static String key(Book b) {
        if(b.discoveryKey!=null)return b.discoveryKey;
        String title=Normalizer.normalize(b.title,Normalizer.Form.NFKC);
        String voice=Normalizer.normalize(b.teller,Normalizer.Form.NFKC).trim()
                .replaceFirst("^(?:演播|主播|播音)[: ]+","");
        voice=PLATFORM.matcher(voice).replaceFirst("").trim();
        if(Topics.isStory(b)){
            for(Topics.Topic t:Topics.ALL){
                if(!t.storytelling||t.label.equals("其他评书")||t.label.equals("粤语评书"))continue;
                String actor=t.label;
                if(voice.contains(actor)||title.startsWith(actor+":")||title.startsWith(actor+"|")
                        ||title.startsWith(actor+"评书")){
                    voice=actor;
                    if(title.startsWith(actor))title=title.substring(actor.length()).replaceFirst("^(?:评书)?[:| ]+","");
                    break;
                }
            }
        }
        String name=SEPARATOR.split(BADGE.matcher(title).replaceAll(""),2)[0];
        // Preserve a season or volume even when it follows the marketing separator.
        Matcher part=PART.matcher(title);
        if(part.find()&&!name.contains(part.group()))name+=part.group();
        name=DECORATION.matcher(name).replaceAll("").toLowerCase(Locale.ROOT);
        if(name.isEmpty()||voice.isEmpty()||voice.equals("佚名")||voice.equals("未知")
                ||voice.equals("不详")||voice.equals("群星"))return b.discoveryKey=b.id;
        return b.discoveryKey=name+"\n"+voice.toLowerCase(Locale.ROOT);
    }

    static boolean better(Book candidate,Book old){
        if(candidate.available()!=old.available())return candidate.available();
        boolean partial=INCOMPLETE.matcher(candidate.title).find();
        if(partial!=INCOMPLETE.matcher(old.title).find())return !partial;
        return candidate.count>old.count;
    }

    // Keep the first position when a better edition arrives on a later page.
    static boolean merge(List<Book> shown,List<Book> pending,Collection<Book> incoming){
        Set<String> ids=new HashSet<>();
        Map<String,Integer> positions=new HashMap<>();
        int split=shown.size();
        for(int i=0;i<split+pending.size();i++){
            Book b=i<split?shown.get(i):pending.get(i-split);
            ids.add(b.id);
            positions.put(key(b),i);
        }
        boolean changed=false;
        for(Book b:incoming){
            if(!ids.add(b.id))continue;
            String version=key(b);
            Integer index=positions.get(version);
            if(index==null){
                positions.put(version,split+pending.size());
                pending.add(b);
            }else{
                List<Book> dest=index<split?shown:pending;
                int row=index<split?index:index-split;
                if(better(b,dest.get(row))){
                    dest.set(row,b);
                    if(index<split)changed=true;
                }
            }
        }
        return changed;
    }
    static void merge(List<Book> dest,Collection<Book> incoming){
        merge(Collections.emptyList(),dest,incoming);
    }
}
