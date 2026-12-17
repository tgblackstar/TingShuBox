package com.tingshubox.app;

import java.util.regex.Pattern;

/** Home tabs only. An unlabelled programme needs positive evidence of fiction. */
final class NovelFilter {
    private static final Pattern OTHER = Pattern.compile(
        "新闻|新聞|头条|頭條|时政|時政|资讯|資訊|热点速递|焦点访谈|今日说法|联播|聯播|央視|央视"
        +"|相声|相聲|小品|曲艺|曲藝|二人转|二人轉|德云社|德雲社|郭德纲|郭德綱|脱口秀|脫口秀|笑话|笑話|段子|综艺|綜藝|戏曲|戲曲|京剧|京劇|豫剧|越剧|黄梅戏"
        +"|历史|歷史|曆史|史记|史記|通史|正史|野史|史话|史話|史料|朝代史|中国史|中國史|世界史|三国史|三國史|朝那些事|断代史|历史剧|明史|清史|宋史|唐史|春秋史|汉史|大国兴衰|二战|二戰|资治通鉴|資治通鑑|明朝那些事|百家讲坛|百家講壇"
        +"|纪实|紀實|纪事|纪录片|紀錄片|真实案件|真實案件|人物传记|人物傳記|回忆录|人物专访|访谈|普法|法制节目|国学|國學|散文|诗词|詩詞|朗诵|朗誦"
        +"|英语|英語|外语教学|考研|高考|育儿|家庭教育|亲子|儿童故事|童话|寓言|绘本|课程|讲座|培训|科普|养生|健康讲堂|中医讲堂|冥想|助眠|白噪音|轻音乐|纯音乐|音乐会"
        +"|财经|財經|理财|股市|商业评论|心理学|佛经|读书会|讲书|说书解读|小说解读|小说推荐|小说排行榜|小说点评|小说盘点|小说写作|小说教程|播客|电台节目|广播电台");
    private static final Pattern HISTORY = Pattern.compile(
        "朝代|三国演义|三國演義|上下五千年|春秋战国|大明王朝|大唐王朝|大秦帝国|汉朝|唐朝|明朝|宋朝|清朝|大清王朝|帝王传|中国近代|中国古代史|讲古今|讲三国|说三国|品三国");
    private static final Pattern CATEGORY = Pattern.compile(
        "小说|小說|玄幻|奇幻|武侠|武俠|仙侠|仙俠|修真|修仙|言情|甜宠|甜寵|青春校园|青春校園|都市|悬疑|懸疑|推理|恐怖|惊悚|驚悚|灵异|靈異"
        +"|科幻|末世|末日|刑侦|刑偵|官场|官場|商战|商戰|军事幻想|古言|宫斗|宮鬥|穿越|重生|网游|網遊|游戏竞技|耽美|纯爱|純愛|女频|男频|轻幻想|幻想言情");
    private static final Pattern TITLE = Pattern.compile(
        "小说|小說|玄幻|奇幻|仙侠|仙俠|武侠|武俠|修仙|修真|修炼|洪荒|仙尊|仙帝|剑仙|仙逆|言情|甜宠|甜寵|古言|宫斗|宮鬥|宅斗|豪门|霸总|双男主|双女主|女强|男频|女频|爽文"
        +"|都市异能|都市修|都市重生|穿越|重生|系统流|无限流|快穿|种田文|網遊|网游|科幻|末世|末日|丧尸|悬疑|懸疑|灵异|靈異|惊悚|驚悚|盗墓|盜墓|克苏鲁|官场|商战|刑侦推理|探案|耽美|双洁"
        +"|网文|網文|影视原著|影视剧原著|电视剧原著|影视同名原著|漫画原著|动漫原著|原著改编|起点中文网");
    private static final Pattern PROGRAMME = Pattern.compile(
        "头条|新闻|娱乐|综艺|脱口秀|相声|评书|評書|曲艺|历史|军事|文学名著赏析|读物|理论|讲解|讲坛|教程|纪实|英[文语]|人物|传记|纪实|艺术|人文|国学|社科|文化|百科|教育|少儿|儿童|亲子|商业财经|生活|时尚|旅游|音乐|健康|养生|培训|情感电台|知识|管理|社会|科技|体育|戏曲|非虚构|课程|故事会");
    private static final Pattern AUDIO_FORMAT = Pattern.compile("有声剧|有聲劇|广播剧|廣播劇|有声书|有聲書|文学|文学名著|名著|连载|完结");
    private NovelFilter(){}
    static boolean isNovelCategory(String category){return CATEGORY.matcher(category).find();}
    static boolean accepts(Book b){
        if(b.homeNovel==null)b.homeNovel=classify(b);
        return b.homeNovel;
    }
    // Preserve all exclusions. Only a missing genre can be supplied by an eligible sibling.
    static boolean unlabelled(Book b){
        String label=b.genre.trim();
        return (label.isEmpty()||label.equals("未分类")||AUDIO_FORMAT.matcher(label).matches())
                &&!Topics.isStory(b)&&!OTHER.matcher(b.title).find()&&!HISTORY.matcher(b.title).find()
                &&!OTHER.matcher(b.teller).find()&&!OTHER.matcher(b.author).find();
    }
    private static boolean classify(Book b){
        String category=b.genre.trim();
        String subject=category+" "+b.title;
        if(OTHER.matcher(subject).find()||HISTORY.matcher(subject).find()||PROGRAMME.matcher(category).find())return false;
        if(OTHER.matcher(b.teller).find()||OTHER.matcher(b.author).find())return false;
        if(CATEGORY.matcher(category).find())return true;
        if(!category.isEmpty()&&!AUDIO_FORMAT.matcher(category).matches())return false;
        return TITLE.matcher(b.title).find();
    }
}
