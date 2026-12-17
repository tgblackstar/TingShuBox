package com.tingshubox.app;

import java.util.*;

/** Each label maps to one or more explicit browsing queries. Names never populate the search field. */
final class Topics {
    // One rule for rankings, saved pages, local selections and live query results.
    static boolean isStory(Book b) {
        String text=b.genre+" "+b.title+" "+b.teller+" "+b.author;
        if(text.contains("评书")||text.contains("評書")||text.contains("评话")
                ||text.contains("評話")||text.contains("讲古")||text.contains("講古"))return true;
        for(Topic t:ALL) {
            if(!t.storytelling)continue;
            // Two-character names are also frequent prefixes of unrelated names.
            if(t.label.length()==2){
                if(b.teller.equals(t.label)||b.author.equals(t.label)
                        ||b.title.startsWith(t.label+"：")||b.title.startsWith(t.label+"|"))return true;
            }else if(text.contains(t.label))return true;
        }
        return text.contains("吴儒")||text.contains("韩占军");
    }

    static final class Topic {
        final String label;
        final String[] terms;
        final boolean storytelling;
        Topic(boolean storytelling, String label, String... terms) {
            this.storytelling=storytelling;
            this.label=label;
            this.terms=terms;
        }
        boolean all(){return label.equals("全部分类");}
        boolean unclassified(){return terms.length==0;}
        String key(int part){return "topic_"+(all()&&storytelling?"评书_":"")+label+"_"+part;}
        boolean accepts(Book book){
            if (!book.available()) return false;
            String text=book.title+" "+book.teller+" "+book.author;
            if(storytelling!=isStory(book))return false;
            if(all())return true;
            if (unclassified()) {
                if(book.web&&!book.genre.isEmpty())return false;
                for(Topic topic:ALL) {
                    if(text.contains(topic.label))return false;
                    for(String word:topic.terms) if(text.contains(word))return false;
                }
                return true;
            }
            if(!storytelling) return true;
            if(label.equals("其他评书")){
                for(Topic topic:ALL)
                    if(topic.storytelling && topic!=this && text.contains(topic.label)) return false;
                return true;
            }
            for(String word:terms)if(text.contains(word))return true;
            return false;
        }
        List<Book> local(Collection<Book> books,int part) {
            List<Book> result=filter(books);
            if(!all()&&!unclassified()&&!label.equals("其他评书")){
                String word=terms[part];
                result.removeIf(b->!b.genre.equals(label)&&!(b.title+" "+b.teller+" "+b.author).contains(word));
            }
            return result;
        }
        List<Book> filter(Collection<Book> books) {
            Map<String,Book> unique=new LinkedHashMap<>();
            for(Book b:books)if(accepts(b))unique.put(b.id,b);
            return new ArrayList<>(unique.values());
        }
    }
    static final Topic NOVELS=new Topic(false,"全部分类","小说");
    static final Topic STORIES=new Topic(true,"全部分类","评书");
    static final Topic[] ALL={
        new Topic(false, "玄幻奇幻", "玄幻", "奇幻", "洪荒"),
        new Topic(false, "武侠小说", "武侠", "江湖", "金庸"),
        new Topic(false, "言情通俗", "言情", "甜宠", "爱情"),
        new Topic(false, "相声小品", "相声", "小品", "郭德纲"),
        new Topic(false, "恐怖惊悚", "恐怖", "惊悚", "鬼故事"),
        new Topic(false, "官场商战", "官场", "商战", "职场"),
        new Topic(false, "历史军事", "历史", "军事", "战争"),
        new Topic(false, "百家讲坛", "百家讲坛", "易中天", "于丹"),
        new Topic(false, "刑侦反腐", "刑侦", "反腐", "破案"),
        new Topic(false, "有声文学", "文学", "名著", "散文"),
        new Topic(false, "人物纪实", "传记", "纪实", "名人"),
        new Topic(false, "广播剧", "广播剧", "有声剧"),
        new Topic(false, "英文读物", "英语", "英文", "双语"),
        new Topic(false, "轻音清心", "轻音乐", "助眠", "冥想"),
        new Topic(false, "二人转", "二人转", "东北二人转"),
        new Topic(false, "健康养生", "养生", "健康", "中医"),
        new Topic(false, "综艺娱乐", "综艺", "娱乐", "搞笑"),
        new Topic(false, "头条", "新闻", "头条", "热点"),
        new Topic(false, "戏曲", "戏曲", "京剧", "越剧"),
        new Topic(false, "脱口秀", "脱口秀", "段子"),
        new Topic(false, "商业财经", "财经", "商业", "经济"),
        new Topic(false, "亲子教育", "亲子", "育儿", "家庭教育"),
        new Topic(false, "教育培训", "教育", "学习", "培训"),
        new Topic(false, "时尚生活", "生活", "美食", "旅行"),
        new Topic(false, "童话寓言", "童话", "寓言", "儿童故事"),
        new Topic(false, "网游竞技","网游","电竞"),
        new Topic(false, "未分类"),
        new Topic(false, "悬疑灵异", "悬疑灵异", "悬疑", "灵异"),
        new Topic(false, "都市现代", "都市", "现代"),
        new Topic(false, "仙侠修仙", "修仙", "仙侠", "修真"),
        new Topic(false, "科幻", "科幻", "星际", "未来"),
        new Topic(false, "末世", "末世", "末日", "丧尸"),
        new Topic(false, "历史架空", "架空", "穿越", "历史穿越"),
        new Topic(false, "青春校园", "校园", "青春"),
        new Topic(false, "女生爱听", "女频", "甜宠", "女强"),
        new Topic(false, "古代言情", "古言", "古代言情", "宫斗"),
        new Topic(false, "耽美", "耽美", "纯爱", "双男主"),
        new Topic(true, "单田芳", "单田芳"),
        new Topic(true, "刘兰芳", "刘兰芳"),
        new Topic(true, "田连元", "田连元"),
        new Topic(true, "袁阔成", "袁阔成"),
        new Topic(true, "连丽如", "连丽如"),
        new Topic(true, "孙一", "孙一"),
        new Topic(true, "王子封臣", "王子封臣"),
        new Topic(true, "马长辉", "马长辉"),
        new Topic(true, "吴儒书场", "吴儒书场", "吴儒"),
        new Topic(true, "王军", "王军"),
        new Topic(true, "王玥波", "王玥波"),
        new Topic(true, "石连君", "石连君"),
        new Topic(true, "粤语评书", "粤语评书", "粤语讲古", "粤语"),
        new Topic(true, "关永超", "关永超"),
        new Topic(true, "张少佐", "张少佐"),
        new Topic(true, "田战义", "田战义"),
        new Topic(true, "其他评书", "评书", "评话", "讲古"),
    };
}

