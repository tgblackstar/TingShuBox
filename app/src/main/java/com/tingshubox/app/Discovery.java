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
    private static final Pattern CREDIT=Pattern.compile("(?:^|[,、/]) *主播[: ]*([^,、/ ]{2,12})(?= *[,、/]|$)");
    private static final Pattern DECORATION=Pattern.compile("[《》\\s\\p{Z}]+");
    private static final Pattern SEPARATOR=Pattern.compile("[|丨]");
    private static final Pattern INCOMPLETE=Pattern.compile("非完整版|不完整版|未完整版|残缺版|试听版|节选版");

    static String genre(Book b){
        if(b.homeGenre==null)b.homeGenre=classify(b);
        return b.homeGenre;
    }
    private static String classify(Book b){
        if(Topics.isStory(b))return "评书";
        String explicit=b.genre.trim();
        if(!explicit.isEmpty())return explicit;
        boolean novel=NovelFilter.accepts(b);
        for(Topics.Topic t:Topics.ALL)if(!t.storytelling){
            if(novel&&!NovelFilter.isNovelCategory(t.label))continue;
            for(String word:t.terms)if(b.title.contains(word))return t.label;
        }
        if(novel)return "有声小说";
        return "未分类";
    }
    static final int MIN_EPISODES=301;
    private static final Pattern CHILD=Pattern.compile(
        "儿童|兒童|少儿|少兒|幼儿|幼兒|婴幼|嬰幼|幼教|幼稚园|幼稚園|学龄前|學齡前|学前教育|早教|幼小衔接"
        +"|童话|童話|童谣|童謠|童书|童書|童声故事|儿歌|兒歌|儿时故事|亲子|親子|绘本|繪本|动画片|動畫片"
        +"|宝宝故事|寶寶故事|宝宝巴士|寶寶巴士|睡前故事|睡前小故事|哄睡故事|小朋友|小学生|小學生|孩子听|孩子聽"
        +"|安徒生|格林兄弟|伊索寓言|小猪佩奇|小豬佩奇|汪汪队立大功|汪汪隊立大功|喜羊羊|熊出没|熊出沒"
        +"|少年版|少儿版|低幼|幼年版|[0-9]{1,2}[-~至到—][0-9]{1,2}[岁歲](?:适听|適聽|故事|启蒙)");
    private static final Pattern FOR_KIDS=Pattern.compile(
        "儿童|兒童|少儿|少兒|幼儿|幼兒|童话|童話|绘本|繪本|亲子共读|親子共讀|睡前故事|小朋友们|小朋友們"
        +"|(?:讲给|寫給|写给|献给|适合|專為|专为|面向)(?:[0-9岁歲至到~—\\-]+)?(?:孩子|小朋友|宝宝|寶寶|小学生)");
    // Check the raw title before removing bracketed labels for display or deduplication.
    private static final Pattern ROMANCE=Pattern.compile(
        "言[\\s\\p{Z}]*情|古言|[现現]言|甜[宠寵]|[虐婚][恋戀]|先婚[后後][爱愛]|[总總]裁[宠寵]|霸[总總]|[宠寵]妻|[闪閃]婚|[娇嬌]妻"
        +"|[爱愛]情小[说說]|[恋戀][爱愛](?:小[说說]|日常|甜[剧劇])|[谈談][恋戀][爱愛]|[恋戀][爱愛][游遊][戏戲]|[宠寵]文|甜文|[现現]代[纯純][爱愛]|古代[纯純][爱愛]");
    private static final Pattern ROMANCE_TAG=Pattern.compile(
        "(?:^|[【\\[|｜丨/、:：,，#\\s])(?:都市|古代|青春|校园|校園|浪漫)?(?:[爱愛]情|[恋戀][爱愛]|[纯純][爱愛])(?:$|[】\\]|｜丨/、,，#\\s])");
    private static final Pattern ROMANCE_BLURB=Pattern.compile(
        "言情(?:小[说說]|作品|名著|佳作|大作|文|[剧劇])|(?:[类類]型|分[类類]|[标標][签籤]|题材|題材)[:：][^。\\n]{0,16}(?:言情|甜[宠寵]|古言|[现現]言)");
    static boolean romanceTags(String text){
        return !text.isEmpty()&&(ROMANCE.matcher(text).find()||ROMANCE_TAG.matcher(text).find());
    }
    static boolean romance(Book b){
        if(b.romanceMetadata)return true;
        if(b.homeRomance==null)b.homeRomance=romanceTags(b.genre)||romanceTags(b.title)
                ||ROMANCE_BLURB.matcher(b.intro).find();
        return b.homeRomance;
    }
    private static final Pattern OFFICE_BUSINESS=Pattern.compile(
        "官[\\s\\p{Z}]*[场場]|商[\\s\\p{Z}]*[战戰]|官途|仕途|宦海|官路|官[运運]亨通|商海浮沉|商界[风風][云雲]");
    private static final Pattern OFFICE_BUSINESS_BLURB=Pattern.compile(
        "(?:官[场場]|商[战戰])(?:小[说說]|[类類]|作品|爽文|[剧劇]|[题題]材)|(?:[类類]型|分[类類]|[标標][签籤]|[题題]材)\\s*[:：][^。\\n]{0,24}(?:官[场場]|商[战戰]|仕途|官途)");
    static boolean officeBusinessTags(String text){
        return !text.isEmpty()&&OFFICE_BUSINESS.matcher(text).find();
    }
    static boolean officeBusiness(Book b){
        if(b.officeBusinessMetadata)return true;
        if(b.homeOffice!=null)return b.homeOffice;
        return b.homeOffice=officeBusinessTags(b.genre)||officeBusinessTags(b.title)
                ||(!b.intro.isEmpty()&&OFFICE_BUSINESS_BLURB.matcher(b.intro).find())
                ||genre(b).equals("官场商战");
    }
    private static final Pattern NEWS=Pattern.compile(
        "新[\\s\\p{Z}]*[闻聞]|[时時]政|[时時]事(?:[热熱]点|[评評][论論]|速[递遞]|[报報]道|解[读讀])|[资資][讯訊](?:播[报報]|速[递遞]|快[报報])|早安中国|焦点访谈|今日[头頭][条條]|[资資][讯訊]|[联聯]播|[热熱][点點]速[递遞]|[热熱]点快[讯訊]|(?i:\\bnews\\b)");
    private static final Pattern SHORT_NEWS=Pattern.compile("(?:^|[ ,，/|、])(?:[时時]事|[资資][讯訊]|快[讯訊]|早[报報]|晚[报報])(?:$|[ ,，/|、])");
    private static final Pattern NEWS_DESCRIPTION=Pattern.compile("(?:[类類]型|分[类類]|[标標][签籤]|每日|每天|[实實][时時]|播[报報])[^。\\n]{0,10}(?:新[闻聞]|[时時]政|[时時]事[资資][讯訊])");
    private static final Pattern SPACE=Pattern.compile("[\\s\\p{Z}]+");
    static boolean newsTags(String text){
        return !text.isEmpty()&&(NEWS.matcher(text).find()||SHORT_NEWS.matcher(text).find());
    }
    static boolean news(Book b){
        if(b.newsMetadata)return true;
        if(b.homeNews==null)b.homeNews=newsTags(b.title)||newsTags(b.genre)||newsTags(b.teller)||newsTags(b.author)
            ||NEWS_DESCRIPTION.matcher(b.intro).find();
        return b.homeNews;
    }
    static boolean hiddenGenre(Book b){return romance(b)||officeBusiness(b)||news(b);}
    static boolean forChildren(Book b){
        if(b.childMetadata)return true;
        if(b.homeKids!=null)return b.homeKids;
        String tags=SPACE.matcher(b.title+" "+b.genre+" "+b.teller+" "+b.author).replaceAll("");
        return b.homeKids=CHILD.matcher(tags).find()||FOR_KIDS.matcher(b.intro).find();
    }
    static void prepare(Book b){
        homeKey(b);genre(b);hiddenGenre(b);forChildren(b);NovelFilter.accepts(b);NovelFilter.unlabelled(b);

    }
    static boolean onHome(Book b,int channel){
        return onHome(b,channel,b.count);
    }
    static boolean onHome(Book b,int channel,int episodes){
        return (channel==4?episodes>0:episodes>=MIN_EPISODES)&&homeCandidate(b,channel);
    }
    static boolean homeCandidate(Book b,int channel){
        return !hiddenGenre(b)&&matchesChannel(b,channel);
    }
    static boolean matchesChannel(Book b,int channel){
        if(!b.available()||forChildren(b))return false;
        String label=genre(b);
        if(label.contains("言情"))return false;
        if(channel==4)return label.equals("评书")||BookSource.of(b)==BookSource.XS&&label.equals("相声");
        return !label.equals("评书")&&NovelFilter.accepts(b);
    }

    private static final Pattern HOME_TAG=Pattern.compile("^(?:【|\\[)(?:官[场場]|商[战戰]|官[场場]商[战戰])(?:小[说說])?(?:】|\\])\\s*");
    private static final Pattern HOME_SUFFIX=Pattern.compile(
        "(?:\\s*(?:\\((?:多人(?:有声)?剧|多人播讲|多人版|双播版|免费|完结版|有声小说|有声书|广播剧|连载中)\\)"
        +"|【(?:多人剧|免费|有声小说|连载中)】|有声小说|有声书|\\s+免费))+$");

    private static final Pattern EDITION=Pattern.compile(
        "\\s*[（(【\\[]\\s*(?:(?:共|全|更新至第?)?\\d{1,6}[集回段章]|(?:演播|播音|主播)[:： ]?[^)】\\]]{1,24}|[^)】\\]]{1,20}(?:演播|播讲|播音)|多人有声剧|多人剧|精品版|完结版|完整版|连载中|免费版)\\s*[）)】\\]]\\s*$");
    // The homepage represents works, while search, playback and storage keep their edition IDs.
    static String homeKey(Book b){
        if(b.homeKey!=null)return b.homeKey;
        String full=Normalizer.normalize(CardDetails.title(b),Normalizer.Form.NFKC).trim();
        String title=HOME_TAG.matcher(BADGE.matcher(full).replaceAll("").trim()).replaceFirst("");
        if(Topics.isStory(b)){
            for(Topics.Topic t:Topics.ALL){
                if(!t.storytelling||t.label.endsWith("评书")||!title.startsWith(t.label))continue;
                String rest=title.substring(t.label.length()).replaceFirst("^(?:评书)?[:|丨 ]+","");
                if(!rest.isEmpty()&&rest.length()<title.length()-t.label.length())title=rest;
                break;
            }
        }
        String name=SEPARATOR.split(title,2)[0].trim();
        String old;
        do{
            old=name;
            name=HOME_SUFFIX.matcher(name).replaceFirst("").trim();
            name=EDITION.matcher(name).replaceFirst("").trim();
            if(!b.teller.isEmpty()&&name.endsWith("("+b.teller+")"))
                name=name.substring(0,name.length()-b.teller.length()-2).trim();
        }while(!old.equals(name));
        Matcher part=PART.matcher(title);
        if(part.find()&&!name.contains(part.group()))name+=part.group();
        name=DECORATION.matcher(name).replaceAll("").toLowerCase(Locale.ROOT);
        return b.homeKey=name.isEmpty()?b.id:name;
    }

    static String key(Book b) {
        if(b.discoveryKey!=null)return b.discoveryKey;
        String title=Normalizer.normalize(b.title,Normalizer.Form.NFKC);
        String voice=Normalizer.normalize(b.teller,Normalizer.Form.NFKC).trim()
                .replaceFirst("^(?:演播|主播|播音)[: ]+","");
        voice=PLATFORM.matcher(voice).replaceFirst("").trim();
        Matcher credit=CREDIT.matcher(voice);
        if(credit.find()){String narrator=credit.group(1);if(!credit.find())voice=narrator;}
        if(voice.endsWith("讲故事")&&voice.length()>4){
            String name=voice.substring(0,voice.length()-3);
            if(title.contains(name+"多播版")||title.contains(name+"演播"))voice=name;
        }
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
