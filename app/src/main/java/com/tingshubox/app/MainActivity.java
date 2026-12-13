package com.tingshubox.app;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import android.text.*;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import androidx.media3.common.*;
import org.json.*;
import java.io.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class MainActivity extends Activity {
    private static final int BG=0xfff5f8f8, WHITE=Color.WHITE, INK=0xff142e36, SUB=0xff5c7179,
            GREEN=0xff00796e, MINT=0xffdcf3ed, WARM=0xffae5326, PALE=0xffebf1f2;
    private static final int PICK_AUDIO=7203;
    private enum Page { HOME, SHELF, HISTORY, LOCAL, SEARCH, ALBUM, TOPICS, BROWSE }
    private final List<Book> topicBooks=new ArrayList<>();
    private List<Book> selection;
    private Topics.Topic topic;
    private int part, topicNext, topicScroll, sourceRow, sourceY;
    private long topicCooldown;
    private String topicNote="",sourceInput="";
    private Page topicSource=Page.HOME;
    private ScrollView directory;
    private SharedPreferences topicPrefs;
    private final List<Book> allTopicBooks=new ArrayList<>();
    private BrowseStats metrics;
    private int sortMode,statusMode;
    private LinearLayout nav;
    private boolean loadingStats;
    private TextView browseEmpty;
    private FrameLayout resultArea;
    private Page page=Page.HOME, origin=Page.HOME;
    private final ArrayList<Book> searchResults=new ArrayList<>(), shelf=new ArrayList<>(), history=new ArrayList<>(), home=new ArrayList<>();
    private final ArrayList<Track> chapters=new ArrayList<>(), localTracks=new ArrayList<>();
    private Book selectedBook;
    private int nextPage, returnIndex, returnTop, feature;
    private boolean popular, fetching, bound, seeking, reverse;
    private String lastQuery="", lastMedia="", lastCover="";
    private SharedPreferences prefs;
    private Api275 api;
    private Covers covers;
    private PlaybackService playback;
    private LinearLayout root, header, searchRow, playerCard, status;
    private FrameLayout playerCover;
    private TextView nowTitle, timeLabel, hint, speed, follow, resume, order, clearHistory, resultCount;
    private EditText searchInput;
    private ListView list;
    private SeekBar seekbar;
    private Glyph toggle;
    private final Glyph[] icons=new Glyph[4];
    private final TextView[] names=new TextView[4];
    private final RowAdapter adapter=new RowAdapter();
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Runnable ticker=new Runnable(){
        public void run(){ updatePlayer(); handler.postDelayed(this,1000); }
    };
    private final ServiceConnection connection=new ServiceConnection(){
        public void onServiceConnected(ComponentName name, IBinder binder) {
            if(!(binder instanceof PlaybackService.LocalBinder))return;
            playback=((PlaybackService.LocalBinder) binder).service(); updatePlayer();
        }
        public void onServiceDisconnected(ComponentName name){ playback=null; }
    };
    private int dp(float v){return Math.round(v*getResources().getDisplayMetrics().density);}
    private GradientDrawable rounded(int color,int r) {
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(r));return d;
    }
    private LinearLayout group(boolean vertical) {
        LinearLayout l=new LinearLayout(this);
        l.setOrientation(vertical?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }
    private LinearLayout row() {return group(false);}
    private LinearLayout col() {return group(true);}
    private LinearLayout.LayoutParams size(int w,int h){
        return new LinearLayout.LayoutParams(w<0?w:dp(w),h<0?h:dp(h));
    }
    private LinearLayout.LayoutParams fill(int height) {
        LinearLayout.LayoutParams lp=size(0,height);lp.weight=1;return lp;
    }
    private LinearLayout.LayoutParams gap(LinearLayout.LayoutParams lp,int left,int top,int right,int bottom){
        lp.setMargins(dp(left),dp(top),dp(right),dp(bottom)); return lp;
    }
    private TextView label(String text,int sp,int color,boolean bold){
        TextView t=new TextView(this);
        t.setText(text); t.setTextSize(sp); t.setTextColor(color); t.setGravity(Gravity.CENTER_VERTICAL);
        t.setMaxLines(1);t.setEllipsize(TextUtils.TruncateAt.END);
        if(bold)t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }
    private TextView action(String text,int fg,int bg,Runnable run){
        TextView t=label(text,14,fg,true); t.setGravity(Gravity.CENTER);
        t.setBackground(rounded(bg,12));t.setPadding(dp(10),0,dp(10),0);
        t.setOnClickListener(v->run.run());
        return t;
    }
    private Glyph icon(int type,String desc,Runnable click){
        Glyph g=new Glyph(this,type,INK,desc);
        if(click!=null)g.setOnClickListener(v->click.run());return g;
    }
    private FrameLayout art(Book b,int radius,int sp){
        FrameLayout frame=covers.create(this,dp(radius),sp);
        if(b!=null)covers.bind(frame,b);
        return frame;
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        prefs=getSharedPreferences("tingbox_library",MODE_PRIVATE);
        prefs.edit().remove("last_query").apply();
        metrics=new BrowseStats(getApplicationContext());
        topicPrefs=getSharedPreferences("topic_books",MODE_PRIVATE);
        covers=new Covers(this); api=new Api275(this);
        shelf.addAll(Listening.read(prefs,"shelf"));
        restoreLocalFiles();
        buildUi();
        show(Page.HOME);
        bound=bindService(new Intent(this,PlaybackService.class),connection,Context.BIND_AUTO_CREATE);
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},2701);
    }
    private void buildUi(){
        root=col();root.setBackgroundColor(BG);
        root.setFocusableInTouchMode(true);
        setContentView(root);
        if(Build.VERSION.SDK_INT>=35) root.setOnApplyWindowInsetsListener((v,ins)->{
            android.graphics.Insets i=ins.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
            v.setPadding(i.left,i.top,i.right,i.bottom);return ins;
        });
        header=col();root.addView(header,size(-1,-2));
        searchRow=row();searchRow.setBackground(rounded(WHITE,15));
        LinearLayout topicsButton=row();
        topicsButton.setGravity(Gravity.CENTER);
        topicsButton.setBackground(rounded(GREEN,12));
        topicsButton.setOnClickListener(v->enterTopics());
        topicsButton.addView(new Glyph(this,Glyph.TOPICS,WHITE,null),size(19,20));
        topicsButton.addView(label("分类",14,WHITE,true),gap(size(-2,38),4,0,0,0));
        searchRow.addView(topicsButton,gap(size(72,38),4,0,10,0));
        searchInput=new EditText(this);
        searchInput.setTextColor(INK);searchInput.setTextSize(15);searchInput.setSingleLine();
        searchInput.setBackground(null);searchInput.setPadding(0,0,0,0);
        searchInput.setHint("书名、作者或演播者");searchInput.setHintTextColor(SUB);
        searchInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchInput.setOnEditorActionListener((v,a,e)->{
            if(a!=EditorInfo.IME_ACTION_SEARCH)return false;
            doSearch();return true;
        });
        searchRow.addView(searchInput,fill(46));
        Glyph clear=icon(Glyph.CLEAR,"清空搜索",()->{
            searchInput.setText("");
            if(page==Page.SEARCH)show(Page.HOME);
        });
        clear.setVisibility(View.GONE);
        searchInput.addTextChangedListener(new TextWatcher(){
            public void onTextChanged(CharSequence s,int start,int before,int count){
                clear.setVisibility(s.length()==0?View.GONE:View.VISIBLE);
            }
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(Editable s){}
        });
        searchRow.addView(clear,size(36,44));
        searchRow.addView(action("搜索",WHITE,GREEN,this::doSearch),gap(size(62,38),0,0,4,0));
        root.addView(searchRow,gap(size(-1,46),16,0,16,6));
        status=row();status.setPadding(dp(18),0,dp(16),0);
        hint=label("",13,SUB,false);hint.setMaxLines(2);
        status.addView(hint,gap(fill(-2),6,4,0,4));root.addView(status,size(-1,-2));
        list=new ListView(this);list.setDivider(null);list.setCacheColorHint(Color.TRANSPARENT);
        list.setPadding(dp(14),0,dp(14),dp(6));list.setClipToPadding(false);
        list.setAdapter(adapter);list.setOnItemClickListener((p,v,i,id)->tap(i));
        list.setOnItemLongClickListener((p,v,i,id)->longPress(i));
        list.setOnScrollListener(new AbsListView.OnScrollListener(){
            public void onScroll(AbsListView view,int first,int visible,int total){}
            public void onScrollStateChanged(AbsListView view,int state){
                if(state==SCROLL_STATE_IDLE && page==Page.BROWSE && !fetching && !loadingStats)
                    requestStats();
            }
        });
        resultArea=new FrameLayout(this);
        resultArea.addView(list,-1,-1);
        browseEmpty=label("",14,SUB,false);
        browseEmpty.setGravity(Gravity.CENTER);browseEmpty.setMaxLines(3);
        browseEmpty.setPadding(dp(20),0,dp(20),0);
        browseEmpty.setVisibility(View.GONE);
        resultArea.addView(browseEmpty,-1,-1);
        root.addView(resultArea,new LinearLayout.LayoutParams(-1,0,1));
        directory=new ScrollView(this);
        directory.setVisibility(View.GONE);
        root.addView(directory,new LinearLayout.LayoutParams(-1,0,1));
        buildPlayer();
        nav=row();nav.setBackgroundColor(WHITE);
        String[] tabs={"首页","订阅","历史","本地"};
        for(int i=0;i<4;i++){
            int index=i;
            LinearLayout cell=col();cell.setGravity(Gravity.CENTER);
            icons[i]=icon(i,tabs[i],null);names[i]=label(tabs[i],12,SUB,true);
            names[i].setGravity(Gravity.CENTER);
            cell.addView(icons[i],size(46,28));cell.addView(names[i],size(-1,20));
            cell.setOnClickListener(v->show(Page.values()[index]));nav.addView(cell,fill(60));
        }
        root.addView(nav,size(-1,60));
    }
    private void buildPlayer(){
        playerCard=col();playerCard.setBackgroundColor(WHITE);
        playerCard.setPadding(dp(12),dp(6),dp(8),0);
        LinearLayout bar=row();playerCover=art(null,8,10);
        bar.addView(playerCover,size(44,46));
        LinearLayout titles=col();
        nowTitle=label("",14,INK,true);timeLabel=label("",11,SUB,false);
        titles.addView(nowTitle,size(-1,24));titles.addView(timeLabel,size(-1,20));
        bar.addView(titles,gap(fill(46),9,0,2,0));
        View.OnClickListener open=v->{
            Book b=playback==null?null:playback.currentBook();
            if(b!=null){if(b.available())loadAlbum(b,false);else show(Page.LOCAL);}
        };
        titles.setOnClickListener(open);playerCover.setOnClickListener(open);
        speed=action("1.0×",GREEN,WHITE,()->{if(playback!=null)playback.cycleSpeed();updatePlayer();});
        speed.setPadding(0,0,0,0);speed.setTextSize(12);bar.addView(speed,size(44,44));
        bar.addView(icon(Glyph.PREV,"上一集",()->{if(playback!=null)playback.previous();}),size(36,44));
        toggle=icon(Glyph.PLAY,"播放",()->{if(playback!=null)playback.toggle();updatePlayer();});
        toggle.setBackground(rounded(GREEN,22));toggle.recolor(WHITE);
        bar.addView(toggle,size(42,42));
        bar.addView(icon(Glyph.NEXT,"下一集",()->{if(playback!=null)playback.next();}),size(36,44));
        playerCard.addView(bar,size(-1,48));
        seekbar=new SeekBar(this);seekbar.setMax(1000);seekbar.setContentDescription("播放进度");
        seekbar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar s){seeking=true;}
            public void onStopTrackingTouch(SeekBar s){
                seeking=false;
                if(playback!=null && playback.player().getDuration()>0)
                    playback.player().seekTo(playback.player().getDuration()*s.getProgress()/1000);
            }
            public void onProgressChanged(SeekBar s,int progress,boolean user){
                if(user && playback!=null && playback.player().getDuration()>0)
                    timeLabel.setText(asTime(playback.player().getDuration()*progress/1000));
            }
        });
        playerCard.addView(seekbar,size(-1,24));playerCard.setVisibility(View.GONE);
        root.addView(playerCard,size(-1,-2));
    }
    private void status(boolean loading,String text) {
        fetching=loading;
        boolean showMessage=!loading && page!=Page.BROWSE && !text.isEmpty();
        status.setVisibility(showMessage?View.VISIBLE:View.GONE);
        hint.setText(showMessage?text:"");
    }
    private void show(Page target) {
        hideKeyboard();api.cancel();metrics.cancel();loadingStats=false;status(false,"");
        page=target;
        nav.setVisibility(target==Page.BROWSE?View.GONE:View.VISIBLE);
        header.removeAllViews();
        resultArea.setVisibility(page==Page.TOPICS?View.GONE:View.VISIBLE);
        browseEmpty.setVisibility(View.GONE);
        directory.setVisibility(page==Page.TOPICS?View.VISIBLE:View.GONE);
        searchRow.setVisibility(page==Page.HOME||page==Page.SEARCH?View.VISIBLE:View.GONE);
        int active=(page==Page.ALBUM?origin:page).ordinal();
        if(active>=4)active=0;
        for(int i=0;i<4;i++){
            int color=active==i?GREEN:SUB;
            names[i].setTextColor(color);icons[i].recolor(color);
            icons[i].setBackground(rounded(active==i?MINT:WHITE,14));
        }
        LinearLayout top=row();
        boolean back=page==Page.ALBUM||page==Page.SEARCH||page==Page.TOPICS||page==Page.BROWSE;
        top.setPadding(dp(back?6:17),0,dp(12),0);
        if(back)top.addView(icon(Glyph.BACK,"返回",this::onBackPressed),size(42,44));
        String[] headings={"听书盒子","我的订阅","收听历史","本地音频","搜索结果","专辑详情","全部分类",topic==null?"":topic.label};
        top.addView(label(headings[page.ordinal()],page==Page.HOME?23:20,INK,true),fill(52));
        header.addView(top,size(-1,56));
        switch(page){
            case TOPICS:topicDirectory(top);break;
            case BROWSE:topicToolbar();break;
            case HOME:
                searchInput.setText("");
                top.addView(label("v"+BuildConfig.VERSION_NAME,12,SUB,false),size(-2,38));
                top.addView(icon(Glyph.REFRESH,"刷新首页",()->refreshHome(true)),size(42,42));
                readHome();refreshHome(false);break;
            case SEARCH:
                searchInput.setText(lastQuery);
                searchInput.setSelection(searchInput.length());
                resultCount=label(searchResults.isEmpty()?"":searchResults.size()+" 个版本",13,SUB,false);
                top.addView(resultCount,size(-2,40));
                if(!lastQuery.isEmpty() && searchResults.isEmpty())status(false,"未找到匹配作品，试试其他关键词");
                break;
            case SHELF:
                top.addView(action("检查更新",GREEN,MINT,this::checkUpdates),size(-2,38));
                if(shelf.isEmpty())status(false,"还没订阅作品。在专辑详情点「＋ 订阅」就能加入这里。");
                break;
            case HISTORY:
                readHistory();
                clearHistory=action("清空",GREEN,MINT,()->confirmForget(null));
                top.addView(clearHistory,size(-2,38));historyHint();break;
            case LOCAL:
                top.addView(action("＋ 导入音频",WHITE,GREEN,this::pickAudio),size(-2,38));
                status(false,localTracks.isEmpty()?"可从手机导入 MP3、M4A 等音频文件。":"长按可从列表移除，不会删除手机文件");
                break;
            case ALBUM:
                top.addView(action("刷新目录",GREEN,MINT,()->loadAlbum(selectedBook,false)),size(-2,38));
                albumHeader();break;
        }
        adapter.notifyDataSetChanged();list.setSelection(0);
    }
    private void enterTopics(){
        topicSource=page;
        sourceRow=list.getFirstVisiblePosition();
        sourceY=list.getChildCount()==0?0:list.getChildAt(0).getTop();
        sourceInput=searchInput.getText().toString();
        show(Page.TOPICS);
    }
    private void topicDirectory(LinearLayout top){
        LinearLayout content=col();
        content.setPadding(dp(14),dp(2),dp(14),dp(12));
        directory.removeAllViews();
        directory.addView(content,new ScrollView.LayoutParams(-1,-2));
        for(boolean stories:new boolean[]{false,true}){
            String title=stories?"评书":"有声小说";
            LinearLayout panel=col();
            panel.setBackground(rounded(WHITE,18));
            panel.setPadding(dp(12),dp(12),dp(12),dp(10));
            content.addView(panel,gap(size(-1,-2),0,0,0,12));
            LinearLayout heading=row();
            View marker=new View(this);
            marker.setBackground(rounded(GREEN,2));
            heading.addView(marker,gap(size(4,17),2,0,8,0));
            heading.addView(label(title,17,INK,true),fill(30));
            TextView count=label("",12,SUB,false);
            heading.addView(count,gap(size(-2,30),0,0,4,0));
            panel.addView(heading,gap(size(-1,30),0,0,0,6));
            int available=getResources().getConfiguration().screenWidthDp-52;
            float font=getResources().getConfiguration().fontScale;
            int columns=Math.min(6,Math.max(2,(int)(available/((stories?72:86)*Math.max(1f,font)))));
            int index=0;
            LinearLayout line=null;
            for(Topics.Topic item:Topics.ALL){
                if(item.storytelling!=stories)continue;
                if(index%columns==0){
                    line=row();
                    panel.addView(line,size(-1,-2));
                }
                boolean selected=topic==item;
                TextView chip=action(item.label,selected?WHITE:INK,selected?GREEN:BG,()->{
                    topicScroll=directory.getScrollY();
                    sortMode=0;statusMode=0;
                    browse(item,0);
                });
                chip.setTextSize(14);chip.setTypeface(selected?Typeface.DEFAULT_BOLD:Typeface.DEFAULT);
                chip.setPadding(dp(2),dp(7),dp(2),dp(7));
                chip.setMinHeight(dp(41));chip.setMaxLines(2);
                GradientDrawable outline=rounded(selected?GREEN:BG,11);
                outline.setStroke(dp(1),selected?GREEN:0xffdce8e6);chip.setBackground(outline);
                line.addView(chip,gap(fill(-2),3,4,3,4));
                index++;
            }
            count.setText(index+" 项");
            for(int i=index;i%columns!=0;i++)line.addView(new View(this),gap(fill(1),3,4,3,4));
            top.addView(action(stories?"评书 ↓":"小说 ↑",GREEN,MINT,()->directory.smoothScrollTo(0,panel.getTop())),
                    gap(size(-2,36),5,0,0,0));
        }
        directory.post(()->{if(page==Page.TOPICS)directory.scrollTo(0,topicScroll);});
    }
    private List<Book> localSelection(){
        if(selection==null){
            selection=new ArrayList<>();
            try(InputStream in=getAssets().open("selection.json");
                java.util.Scanner s=new java.util.Scanner(in,"UTF-8")){
                selection.addAll(Catalog275.parseBooks(new JSONObject(s.useDelimiter("\\A").next()),true).books);
            }catch(Exception ignored){}
        }
        List<Book> available=new ArrayList<>(shelf);
        available.addAll(Listening.read(prefs,Listening.KEY));
        available.addAll(home);available.addAll(searchResults);available.addAll(selection);
        if(topic.all()){
            for(Topics.Topic item:Topics.ALL)if(item.storytelling==topic.storytelling){
                for(int n=0;n<item.terms.length;n++)if(topicPrefs.contains(item.key(n)))
                    available.addAll(Listening.read(topicPrefs,item.key(n)));
            }
        }
        return topic.local(available,part);
    }
    private void browse(Topics.Topic selected,int sub){
        topic=selected;part=sub;topicNext=0;topicNote="";
        allTopicBooks.clear();
        String key=topic.key(part);
        allTopicBooks.addAll(Listening.read(topicPrefs,key));
        boolean cached=!allTopicBooks.isEmpty();
        if(!cached || topic.all())mergeBooks(allTopicBooks,localSelection());
        if(cached)topicNext=topicPrefs.getInt(key+"_next",0);
        show(Page.BROWSE);
        if(!topic.unclassified()&&(!cached||System.currentTimeMillis()-topicPrefs.getLong(key+"_time",0)>900000L))fetchTopic(1);
        else requestStats();
    }
    private static void mergeBooks(List<Book> dest,List<Book> extra){
        java.util.Set<String> ids=new java.util.HashSet<>();
        for(Book b:dest)ids.add(b.id);
        for(Book b:extra)if(ids.add(b.id))dest.add(b);
    }
    private View underlineTab(String text,boolean active,int sp,Runnable onClick){
        LinearLayout box=col();
        box.setGravity(Gravity.CENTER);box.setOnClickListener(v->onClick.run());box.setSelected(active);
        TextView caption=label(text,sp,active?GREEN:SUB,active);
        caption.setGravity(Gravity.CENTER);
        caption.setPadding(dp(8),0,dp(8),0);
        box.addView(caption,size(-2,39));
        View mark=new View(this);mark.setBackground(rounded(active?GREEN:Color.TRANSPARENT,3));
        box.addView(mark,size(Math.min(50,14*text.length()),3));
        return box;
    }
    private void filterLine(String selected,List<String> values,int active,java.util.function.IntConsumer select,boolean genre){
        LinearLayout line=row();
        line.setBackgroundColor(WHITE);
        TextView fixed=label(selected,13,INK,true);
        fixed.setGravity(Gravity.CENTER);
        if(genre && topic.terms.length>1){
            fixed.setText((part==0?topic.label:topic.terms[part])+" ▾");
            fixed.setContentDescription("细分题材");
            fixed.setOnClickListener(v->choosePart());
        }
        line.addView(fixed,size(Math.max(72,Math.round(72*getResources().getConfiguration().fontScale)),42));
        HorizontalScrollView scroller=new HorizontalScrollView(this);
        scroller.setHorizontalScrollBarEnabled(false);scroller.setFillViewport(true);
        scroller.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        LinearLayout choices=row();
        for(int i=0;i<values.size();i++){
            int index=i;
            View t=underlineTab(values.get(i),i==active,14,()->select.accept(index));
            int w=Math.max(64,Math.round((values.get(i).length()*14+16)*getResources().getConfiguration().fontScale));
            LinearLayout.LayoutParams lp=size(w,42);
            if(!genre)lp.weight=1;
            choices.addView(t,lp);
        }
        scroller.addView(choices,new HorizontalScrollView.LayoutParams(-2,dp(42)));
        line.addView(scroller,fill(43));header.addView(line,size(-1,43));
        View divider=new View(this);divider.setBackgroundColor(0xffdfe7e9);
        header.addView(divider,gap(size(-1,1),68,0,0,0));
        View focus=choices.getChildAt(active);
        if(focus!=null)scroller.post(()->scroller.scrollTo(Math.max(0,focus.getLeft()-(scroller.getWidth()-focus.getWidth())/2),0));
    }
    private void choosePart(){
        if(topic.terms.length<2)return;
        new AlertDialog.Builder(this).setTitle(topic.label).setSingleChoiceItems(topic.terms,part,(d,index)->{
            d.dismiss();if(index!=part)browse(topic,index);
        }).show();
    }
    private void changeFilter(int order,int state){
        if(order==sortMode && state==statusMode)return;
        sortMode=order;statusMode=state;
        metrics.cancel();loadingStats=false;
        topicToolbar();
        list.setSelection(0);
        if(!fetching)requestStats();
    }
    private void topicToolbar(){
        header.removeAllViews();
        LinearLayout top=row();top.setBackgroundColor(WHITE);
        top.addView(icon(Glyph.BACK,"切换分类",this::onBackPressed),size(46,48));
        top.addView(new View(this),fill(1));
        for(boolean story:new boolean[]{true,false}){
            top.addView(underlineTab(story?"评书":"小说",topic.storytelling==story,16,()->{
                if(story!=topic.storytelling)browse(story?Topics.STORIES:Topics.NOVELS,0);
            }),size(64,42));
        }
        top.addView(new View(this),fill(1));
        Glyph reload=icon(Glyph.REFRESH,"刷新分类",()->fetchTopic(1));
        if(topic.unclassified())reload.setVisibility(View.INVISIBLE);
        top.addView(reload,size(46,48));
        header.addView(top,size(-1,52));
        filterLine(BookStats.ORDER[sortMode],java.util.Arrays.asList(BookStats.ORDER),sortMode,
            idx->changeFilter(idx,statusMode),false);
        ArrayList<Topics.Topic> group=new ArrayList<>();
        group.add(topic.storytelling?Topics.STORIES:Topics.NOVELS);
        for(Topics.Topic t:Topics.ALL)if(t.storytelling==topic.storytelling)group.add(t);
        List<String> labels=new ArrayList<>();
        for(Topics.Topic t:group)labels.add(t.label);
        filterLine(topic.label,labels,group.indexOf(topic),i->{
            if(group.get(i)!=topic)browse(group.get(i),0);
            else choosePart();
        },true);
        filterLine(BookStats.STATE[statusMode],java.util.Arrays.asList(BookStats.STATE),statusMode,
            idx->changeFilter(sortMode,idx),false);
        applyFilters();
    }
    private void applyFilters(){
        for(Book b:allTopicBooks)metrics.get(b);
        topicBooks.clear();
        topicBooks.addAll(BookStats.filter(allTopicBooks,metrics.data,sortMode,statusMode));
        adapter.notifyDataSetChanged();
    }
    private void updateBrowseEmpty(){
        boolean empty=page==Page.BROWSE && !fetching && !loadingStats && topicNext==0 && topicBooks.isEmpty();
        browseEmpty.setVisibility(empty?View.VISIBLE:View.GONE);
        if(empty)browseEmpty.setText(!topicNote.isEmpty()?topicNote:
            statusMode!=0?"暂无匹配专辑":"暂无可播放专辑");
    }
    private void requestStats(){
        if(page!=Page.BROWSE || fetching || loadingStats)return;
        if(allTopicBooks.isEmpty() || (sortMode==0 && statusMode==0)){
            updateBrowseEmpty();
            return;
        }
        loadingStats=true;
        updateBrowseEmpty();
        // Each batch is applied once, so individual responses don't move the list while reading.
        metrics.request(allTopicBooks,sortMode,statusMode,()->{
            if(page!=Page.BROWSE)return;
            loadingStats=false;
            applyFilters();
            updateBrowseEmpty();
        });
    }
    private void finishTopic(){
        fetching=false;
        applyFilters();
        requestStats();
    }
    private void fetchTopic(int requested){
        if(fetching || page!=Page.BROWSE || topic.unclassified())return;
        if(android.os.SystemClock.elapsedRealtime()<topicCooldown){
            topicNote="书源请求频繁，请稍后刷新";updateBrowseEmpty();return;
        }
        metrics.cancel();loadingStats=false;
        String key=topic.key(part);
        fetching=true;
        topicNote="";
        updateBrowseEmpty();
        api.search(topic.terms[part],requested,new Api275.Callback<Catalog275.Results>(){
            public void onSuccess(Catalog275.Results result){
                List<Book> batch=topic.filter(result.books);
                if(requested==1){
                    allTopicBooks.clear();
                    if(batch.isEmpty())allTopicBooks.addAll(localSelection());
                }
                java.util.Set<String> seen=new java.util.HashSet<>();
                for(Book b:allTopicBooks)seen.add(b.id);
                for(Book b:batch)if(seen.add(b.id))allTopicBooks.add(b);
                if(requested==1 && topic.all())mergeBooks(allTopicBooks,localSelection());
                topicNext=result.more?requested+1:0;
                topicNote="";
                if(allTopicBooks.isEmpty())topicNote="暂无可播放专辑"+(topic.terms.length>1?"，可切换上方题材":"");
                if(requested==1 && !batch.isEmpty()){
                    topicPrefs.edit().putString(key,Listening.encode(batch))
                        .putInt(key+"_next",topicNext).putLong(key+"_time",System.currentTimeMillis()).apply();
                }
                finishTopic();
                if(requested==1)list.setSelection(0);
            }
            public void onError(String error){
                if(error.contains("频繁"))topicCooldown=android.os.SystemClock.elapsedRealtime()+60000L;
                topicNote=allTopicBooks.isEmpty()?error+"，可点右上角刷新":"";
                finishTopic();
            }
        });
    }
    private void readHome(){
        home.clear();
        home.addAll(Listening.read(prefs,popular?"popular":"picks"));
        if(!home.isEmpty())return;
        try(InputStream in=getResources().openRawResource(popular?R.raw.popular:R.raw.picks);
            java.util.Scanner s=new java.util.Scanner(in,"UTF-8")){
            String data=s.useDelimiter("\\A").next();
            home.addAll(Catalog275.parseBooks(new JSONObject(data).optJSONObject("data"),true).books);
        }catch(Exception ignored){}
    }
    private void refreshHome(boolean force){
        String key=popular?"popular":"picks";
        if(!force && !home.isEmpty() && System.currentTimeMillis()-prefs.getLong("sync_"+key,0)<900000)return;
        status(true,"");
        api.rank(popular,new Api275.Callback<Catalog275.Results>(){
            public void onSuccess(Catalog275.Results r){
                home.clear();home.addAll(r.books);
                prefs.edit().putString(key,Listening.encode(home)).putLong("sync_"+key,System.currentTimeMillis()).apply();
                status(false,"");adapter.notifyDataSetChanged();
            }
            public void onError(String msg){status(false,home.isEmpty()?msg:"当前显示已保存的书单，可点右上角刷新");}
        });
    }
    private void checkUpdates(){
        if(fetching || shelf.isEmpty())return;
        status(true,"");
        api.checkSubscriptions(new ArrayList<>(shelf),new Api275.Callback<Map<String,Integer>>(){
            public void onSuccess(Map<String,Integer> updates){
                int changed=0;
                for(int i=0;i<shelf.size();i++){
                    Book old=shelf.get(i);Integer n=updates.get(old.id);
                    if(n==null)continue;
                    if(!prefs.contains("seen_"+old.id))prefs.edit().putInt("seen_"+old.id,old.count).apply();
                    if(n>prefs.getInt("seen_"+old.id,old.count))changed++;
                    shelf.set(i,old.withCount(n));
                }
                persistShelf();adapter.notifyDataSetChanged();
                status(false,"已检查 "+updates.size()+" 本，"+changed+" 本有更新"+(updates.size()<shelf.size()?"，部分书目未能检查":""));
            }
            public void onError(String e){status(false,"检查失败，稍后可重试");}
        });
    }
    private void readHistory(){
        history.clear();history.addAll(Listening.read(prefs,Listening.KEY));
    }
    private void historyHint(){
        clearHistory.setVisibility(history.isEmpty()?View.GONE:View.VISIBLE);
        status(false,history.isEmpty()?"还没有收听记录。开始播放后，会自动记住听到的位置。":"");
    }
    private void confirmForget(Book b){
        new AlertDialog.Builder(this).setTitle(b==null?"清空收听历史？":"删除这条记录？")
            .setMessage("同时移除对应的续听进度。订阅和本地文件会保留。")
            .setPositiveButton("删除",(d,w)->{
                forget(b==null?null:b.id);readHistory();historyHint();adapter.notifyDataSetChanged();
            }).setNegativeButton("取消",null).show();
    }
    private void forget(String id){
        if(playback!=null)playback.forget(id);else Listening.forget(prefs,id);
    }
    private void persistShelf(){prefs.edit().putString("shelf",Listening.encode(shelf)).apply();}
    private int shelfIndex(Book b){
        for(int i=0;i<shelf.size();i++)if(shelf.get(i).id.equals(b.id))return i;
        return -1;
    }
    private void followLabel(){
        boolean subscribed=shelfIndex(selectedBook)>=0;
        follow.setText(subscribed?"已订阅":"＋ 订阅");
        follow.setBackground(rounded(subscribed?MINT:GREEN,12));
        follow.setTextColor(subscribed?GREEN:WHITE);
    }
    private void subscribe(Book b){
        if(shelfIndex(b)>=0){
            new AlertDialog.Builder(this).setTitle("取消订阅？").setMessage(b.shortTitle()+" 的收听记录会保留。")
              .setPositiveButton("取消订阅",(d,w)->{
                  shelf.removeIf(old->old.id.equals(b.id));persistShelf();
                  if(page==Page.ALBUM)followLabel();else show(Page.SHELF);
              }).setNegativeButton("保留",null).show();
        }else{
            shelf.add(0,b);persistShelf();prefs.edit().putInt("seen_"+b.id,b.count).apply();followLabel();message("已加入我的订阅");
        }
    }
    private void doSearch(){
        String keyword=searchInput.getText().toString().trim();
        if(keyword.isEmpty()){message("请输入关键词");return;}
        if(page==Page.SEARCH && fetching && keyword.equals(lastQuery))return;
        lastQuery=keyword;searchResults.clear();nextPage=0;show(Page.SEARCH);fetchPage(1);
    }
    private void fetchPage(int requested){
        status(true,"");
        api.search(lastQuery,requested,new Api275.Callback<Catalog275.Results>(){
            public void onSuccess(Catalog275.Results r){
                java.util.Set<String> ids=new java.util.HashSet<>();
                for(Book b:searchResults)ids.add(b.id);
                for(Book b:r.books)if(ids.add(b.id))searchResults.add(b);
                nextPage=r.more?requested+1:0;
                status(false,searchResults.isEmpty()?"未找到匹配作品，试试其他关键词":"");
                resultCount.setText(searchResults.size()+" 个版本");
                adapter.notifyDataSetChanged();
            }
            public void onError(String e){status(false,"搜索失败，"+e);}
        });
    }
    private void albumHeader(){
        LinearLayout panel=row();panel.setBackground(rounded(WHITE,18));panel.setPadding(dp(12),dp(10),dp(12),dp(10));
        panel.addView(art(selectedBook,10,17),size(82,106));
        LinearLayout info=col();
        TextView title=label(selectedBook.title,16,INK,true);title.setMaxLines(2);
        info.addView(title,size(-1,-2));info.addView(label(selectedBook.byline(),12,SUB,false),size(-1,26));
        LinearLayout actions=row();
        follow=action("",WHITE,GREEN,()->subscribe(selectedBook));followLabel();
        resume=action("读取中",GREEN,MINT,()->{
            if(active(selectedBook)){continueBook(selectedBook);locate();return;}
            if(!chapters.isEmpty())startAlbumAt(Math.max(0,mark(selectedBook).resolve(chapters)));
        });
        follow.setPadding(dp(2),0,dp(2),0);resume.setPadding(dp(2),0,dp(2),0);
        actions.addView(follow,fill(37));actions.addView(resume,gap(fill(37),6,0,0,0));
        info.addView(actions,gap(size(-1,37),0,3,0,0));panel.addView(info,gap(fill(-2),12,0,0,0));
        header.addView(panel,gap(size(-1,-2),14,0,14,0));
        LinearLayout tools=row();
        order=action("目录  ·  "+selectedBook.count+" 集",INK,BG,this::jump);
        order.setGravity(Gravity.CENTER_VERTICAL);tools.addView(order,fill(42));
        tools.addView(action("定位",GREEN,BG,this::locate),size(-2,42));
        TextView sort=action(reverse?"正序":"倒序",GREEN,BG,()->{});
        sort.setOnClickListener(v->{reverse=!reverse;sort.setText(reverse?"正序":"倒序");adapter.notifyDataSetChanged();list.setSelection(0);});
        tools.addView(sort,size(-2,42));header.addView(tools,gap(size(-1,42),8,0,6,0));
    }
    private int realIndex(int i){return reverse?chapters.size()-1-i:i;}
    private void locate(){
        if(chapters.isEmpty())return;
        int pos=mark(selectedBook).resolve(chapters);
        if(active(selectedBook))pos=playback.player().getCurrentMediaItemIndex();
        list.setSelection(realIndex(Math.max(0,Math.min(pos,chapters.size()-1))));
    }
    private void jump(){
        if(chapters.isEmpty())return;
        String[] groups=new String[(chapters.size()+99)/100];
        for(int i=0;i<groups.length;i++)groups[i]="第 "+(100*i+1)+" – "+Math.min(100*i+100,chapters.size())+" 条";
        new AlertDialog.Builder(this).setTitle("跳转目录").setItems(groups,(d,i)->list.setSelection(realIndex(100*i))).show();
    }
    private Listening.Entry mark(Book b){return new Listening.Entry(prefs,b);}
    private boolean active(Book b){return playback!=null && playback.total()>0 && playback.currentBook()!=null && b.id.equals(playback.currentBook().id);}
    private void loadAlbum(Book b,boolean autoResume){
        if(!b.available()){message("这个版本暂无公开目录，请选择其他版本");return;}
        if(page!=Page.ALBUM){
            origin=page;returnIndex=list.getFirstVisiblePosition();
            returnTop=list.getChildCount()>0?list.getChildAt(0).getTop():0;
        }
        if(selectedBook==null || !selectedBook.id.equals(b.id))reverse=false;
        selectedBook=b;chapters.clear();show(Page.ALBUM);status(true,"");
        api.loadTracks(b,new Api275.Callback<List<Track>>(){
            public void onSuccess(List<Track> result){
                chapters.addAll(result);selectedBook=b.withCount(result.size());
                metrics.opened(selectedBook,result);
                int i=shelfIndex(b);
                if(i>=0){
                    shelf.set(i,selectedBook);persistShelf();
                    prefs.edit().putInt("seen_"+b.id,result.size()).apply();
                }
                order.setText("共 "+result.size()+" 集   ▾");
                Listening.Entry e=mark(b);int saved=e.resolve(result);
                resume.setText(active(b)||e.time>0||e.position>0||e.index>0?"继续听":"开始听");
                adapter.notifyDataSetChanged();status(false,"");
                if(saved<0){status(false,"原章节已变动，请重新选集");return;}
                locate();if(autoResume)startAlbumAt(saved);
            }
            public void onError(String error){resume.setText("刷新目录");resume.setOnClickListener(v->loadAlbum(b,autoResume));status(false,"目录加载失败，"+error);}
        });
    }
    private List<Book> books(){
        switch(page){
            case BROWSE:return topicBooks;
            case TOPICS:return java.util.Collections.emptyList();
            case SHELF:return shelf;
            case HISTORY:return history;
            case SEARCH:return searchResults;
            default:return home;
        }
    }
    private void tap(int i){
        switch(page){
            case ALBUM:startAlbumAt(realIndex(i));return;
            case LOCAL:startLocalAt(i);return;
            case HOME:if(i==0)return;i--;break;
            case BROWSE:if(i==topicBooks.size()){if(topicNext>0&&!fetching)fetchTopic(topicNext);return;}break;
            case SEARCH:if(i==searchResults.size()){if(nextPage>0&&!fetching)fetchPage(nextPage);return;}break;
            default:break;
        }
        if(i<0||i>=books().size())return;
        Book b=books().get(i);
        if(b.id.startsWith("local:"))continueBook(b);else loadAlbum(b,false);
    }
    private boolean longPress(int i){
        if(page==Page.HISTORY && i<history.size()){confirmForget(history.get(i));return true;}
        if(page==Page.SHELF && i<shelf.size()){subscribe(shelf.get(i));return true;}
        if(page!=Page.LOCAL || i>=localTracks.size())return false;
        Track t=localTracks.get(i);
        new AlertDialog.Builder(this).setTitle("从列表移除？").setMessage(t.title+"\n不会删除手机原文件。")
            .setPositiveButton("移除",(dialog,w)->{
                forget(Listening.local(t).id);localTracks.remove(t);saveLocalFiles();show(Page.LOCAL);
            }).setNegativeButton("取消",null).show();return true;
    }
    private void continueBook(Book b){
        if(active(b)){
            if(!playback.player().isPlaying())playback.toggle();
            updatePlayer();return;
        }
        if(b.id.startsWith("local:")){
            int pos=mark(b).resolve(localTracks);
            if(pos>=0)startLocalAt(pos);else message("本地文件已移除，请重新导入");
        }else loadAlbum(b,true);
    }
    private void startAlbumAt(int i){
        if(selectedBook==null||i<0||i>=chapters.size())return;
        Listening.Entry e=mark(selectedBook);
        startPlaylist(selectedBook,chapters,i,e.matches(i,chapters.get(i))?e.position:0);
        resume.setText("继续听");
    }
    private void startLocalAt(int i){
        if(i<0||i>=localTracks.size())return;
        startPlaylist(null,localTracks,i,mark(Listening.local(localTracks.get(i))).position);
    }
    private void startPlaylist(Book b,List<Track> tracks,int i,long position){
        if(playback==null){message("播放服务正在启动，请稍后再点一次");return;}
        Book target=b==null?Listening.local(tracks.get(i)):b;
        Player p=playback.player();
        if(active(target)&&p.getCurrentMediaItem()!=null&&p.getCurrentMediaItem().localConfiguration!=null
                &&tracks.get(i).sourceUri.equals(p.getCurrentMediaItem().localConfiguration.uri.toString())){
            if(!p.isPlaying())playback.toggle();
        }else try{
            startForegroundService(new Intent(this,PlaybackService.class).setAction(PlaybackService.ACTION_START));
            playback.playList(b,tracks,i,position);
        }catch(Exception e){message("播放启动失败，请重新选择章节");}
        updatePlayer();
    }
    private String asTime(long millis){
        long s=Math.max(0,millis)/1000;
        return String.format(Locale.US,"%02d:%02d",s/60,s%60);
    }
    private void updatePlayer(){
        if(playback==null||playback.total()==0||playback.currentBook()==null){playerCard.setVisibility(View.GONE);return;}
        playerCard.setVisibility(View.VISIBLE);
        Player p=playback.player();MediaItem m=p.getCurrentMediaItem();
        Book b=playback.currentBook();
        String key=b.id+":"+p.getCurrentMediaItemIndex();
        if(!lastCover.equals(b.id)){covers.bind(playerCover,b);lastCover=b.id;}
        String title=m==null||m.mediaMetadata.title==null?b.shortTitle():m.mediaMetadata.title.toString();
        if(p.getPlayerError()!=null)title="播放失败，点播放重试";
        else if(p.getPlaybackState()==Player.STATE_BUFFERING)title="缓冲中 · "+title;
        nowTitle.setText(title);toggle.playing(p.isPlaying());speed.setText(playback.speed()+"×");
        long pos=Math.max(0,p.getCurrentPosition()),d=Math.max(0,p.getDuration());
        if(!seeking){
            timeLabel.setText(asTime(pos)+" / "+asTime(d));
            seekbar.setProgress(d==0?0:(int)Math.min(1000,pos*1000/d));
        }
        if(!lastMedia.equals(key)){
            lastMedia=key;adapter.notifyDataSetChanged();
        }
    }
    private final SharedPreferences.OnSharedPreferenceChangeListener listener=(sp,key)->{
        if(key==null || page==Page.HOME || page==Page.SEARCH || page==Page.BROWSE || page==Page.TOPICS)return;
        if(Listening.KEY.equals(key)&&page==Page.HISTORY){readHistory();historyHint();}
        if(Listening.KEY.equals(key)||key.startsWith("time_"))adapter.notifyDataSetChanged();
    };
    private void hideKeyboard(){
        ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(searchInput.getWindowToken(),0);
        root.requestFocus();
    }
    private void message(String text){Toast.makeText(this,text,Toast.LENGTH_SHORT).show();}
    @Override protected void onStart(){
        super.onStart();prefs.registerOnSharedPreferenceChangeListener(listener);
        if(page==Page.HISTORY){readHistory();historyHint();}
        adapter.notifyDataSetChanged();handler.post(ticker);
    }
    @Override protected void onStop(){
        prefs.unregisterOnSharedPreferenceChangeListener(listener);handler.removeCallbacks(ticker);
        super.onStop();
    }
    @Override public void onBackPressed(){
        if(page==Page.ALBUM){
            show(origin);
            if(origin==Page.BROWSE)updateBrowseEmpty();
            list.setSelectionFromTop(returnIndex,returnTop);
        }
        else if(page==Page.BROWSE)show(Page.TOPICS);
        else if(page==Page.TOPICS){
            show(topicSource);
            searchInput.setText(sourceInput);searchInput.setSelection(searchInput.length());
            list.setSelectionFromTop(sourceRow,sourceY);
        }
        else if(page!=Page.HOME)show(Page.HOME);
        else super.onBackPressed();
    }
    @Override protected void onDestroy(){
        if(bound)unbindService(connection);
        api.shutdown();metrics.close();covers.close();super.onDestroy();
    }
    private void restoreLocalFiles() {
        localTracks.clear();
        try {
            JSONArray arr = new JSONArray(prefs.getString("local_audio", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject item = arr.optJSONObject(i);
                if (item == null) continue;
                localTracks.add(new Track(i + 1, item.optString("name"), item.optString("uri")));
            }
        } catch (JSONException ignored) { }
    }
    private void saveLocalFiles() {
        JSONArray arr = new JSONArray();
        for (Track t : localTracks) {
            JSONObject v = new JSONObject();
            try { v.put("uri", t.sourceUri); v.put("name", t.title); }
            catch (JSONException ignored) { }
            arr.put(v);
        }
        prefs.edit().putString("local_audio", arr.toString()).apply();
    }
    private void pickAudio() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.setType("audio/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(intent, PICK_AUDIO);
    }
    private void addAudio(Uri uri, int flags) {
        for (Track t : localTracks) if (t.sourceUri.equals(uri.toString())) return;
        try {
            getContentResolver().takePersistableUriPermission(uri, flags & Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception e) { message("文件权限保存失败，文件下次可能无法访问"); }
        String name = uri.getLastPathSegment();
        try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) name = c.getString(0);
        } catch (Exception ignored) { }
        localTracks.add(new Track(localTracks.size() + 1, name == null ? "本地音频" : name, uri.toString()));
    }
    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PICK_AUDIO || resultCode != Activity.RESULT_OK || data == null) return;
        int flags = data.getFlags();
        ClipData clip = data.getClipData();
        if (clip != null) {
            for (int i = 0; i < clip.getItemCount(); i++) addAudio(clip.getItemAt(i).getUri(), flags);
        } else if (data.getData() != null) addAudio(data.getData(), flags);
        saveLocalFiles();
        show(Page.LOCAL);
        status(false, "已导入 " + localTracks.size() + " 个本地音频文件");
    }

    private View homeHeader(){
        LinearLayout wrap=col();
        if(!home.isEmpty()){
            Book pick=home.get(Math.floorMod(feature+4,home.size()));
            FrameLayout panel=new FrameLayout(this);
            GradientDrawable bg=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{0xff123c43,0xff12625d,0xff318379});
            bg.setCornerRadius(dp(19));panel.setBackground(bg);panel.setClipToOutline(true);
            panel.addView(new View(this){
                protected void onDraw(Canvas c){
                    Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
                    p.setStyle(Paint.Style.STROKE);p.setColor(0x277fe6ca);p.setStrokeWidth(dp(0.8f));
                    for(int i=0;i<12;i++){
                        Path line=new Path();float w=getWidth(),h=getHeight();
                        line.moveTo(0,h*(0.88f+i*.034f));
                        line.cubicTo(.5f*w,1.4f*h,.7f*w,h*(.26f+i*.055f),1.04f*w,h*(.65f+i*.048f));
                        c.drawPath(line,p);
                    }
                }
            },-1,-1);
            LinearLayout card=row();card.setPadding(dp(17),dp(13),dp(16),dp(13));
            LinearLayout left=col();
            TextView badge=label(popular?"热 播 精 选":"今 日 推 荐",12,0xffadf2d9,true);
            left.addView(badge,size(-1,20));
            left.addView(label(pick.shortTitle(),21,WHITE,true),size(-1,34));
            left.addView(label(pick.subtitle(),12,0xffd6eee9,false),size(-1,21));
            TextView details=label("查看专辑   ›",13,WHITE,true);left.addView(details,gap(size(-1,25),0,6,0,0));
            card.addView(left,fill(-2));
            FrameLayout cover=art(pick,9,17);cover.setElevation(dp(6));
            card.addView(cover,gap(size(90,108),9,0,0,0));
            panel.addView(card,-1,-2);
            panel.setOnClickListener(v->loadAlbum(pick,false));
            wrap.addView(panel,gap(size(-1,-2),2,6,2,3));
        }
        LinearLayout tabs=row();
        for(int i=0;i<2;i++){
            boolean play=i==1; boolean on=popular==play;
            TextView tab=action(play?"热门":"推荐",on?GREEN:SUB,BG,()->{
                if(play==popular)return;
                popular=play;feature=0;show(Page.HOME);
            });
            tab.setTextSize(on?18:15);tab.setPadding(dp(4),0,dp(10),0);
            tabs.addView(tab,size(-2,46));
        }
        tabs.addView(new View(this),fill(1));
        if(home.size()>1)tabs.addView(action("换一本  ↻",SUB,BG,()->{
            feature=(feature+1)%home.size();adapter.notifyDataSetChanged();
        }),size(-2,44));
        wrap.addView(tabs,size(-1,46));
        return wrap;
    }
    private final class BrowseCell extends LinearLayout{
        final FrameLayout picture=art(null,6,11);
        final TextView title=label("",16,INK,false),teller=label("",13,SUB,false),author=label("",13,SUB,false);
        final TextView stateTag=tag(),countTag=tag(),metric=label("",11,SUB,false);
        private TextView tag(){
            TextView t=label("",11,INK,false);t.setGravity(Gravity.CENTER);
            t.setPadding(dp(5),0,dp(5),0);t.setBackground(rounded(PALE,7));return t;
        }
        BrowseCell(){
            super(MainActivity.this);
            setOrientation(HORIZONTAL);setGravity(Gravity.TOP);
            setPadding(dp(2),dp(10),dp(2),dp(10));
            addView(picture,gap(size(56,56),0,2,14,0));
            LinearLayout details=col();title.setMaxLines(2);
            details.addView(title,size(-1,-2));
            LinearLayout credits=row();
            credits.addView(teller,fill(22));credits.addView(author,gap(fill(22),6,0,0,0));
            details.addView(credits,size(-1,22));
            LinearLayout badges=row();badges.addView(stateTag,size(-2,21));
            badges.addView(countTag,gap(size(-2,21),4,0,0,0));badges.addView(metric,gap(fill(22),6,0,0,0));
            details.addView(badges,size(-1,23));addView(details,fill(-2));
        }
        void bind(Book b){
            covers.bind(picture,b);title.setText(b.title);
            teller.setText("播音："+(b.teller.isEmpty()?"未知":b.teller));
            author.setText("作者："+(b.author.isEmpty()?"佚名":b.author));
            BookStats info=metrics.get(b);
            int state=info.state(b);
            stateTag.setText(BookStats.BADGE[state]);stateTag.setTextColor(state==BookStats.ONGOING?GREEN:INK);
            stateTag.setBackground(rounded(state==BookStats.ONGOING?MINT:PALE,7));
            countTag.setText(b.count+"集");countTag.setVisibility(b.count>0?VISIBLE:GONE);
            String extra=info.metric(sortMode);
            metric.setText(extra.isEmpty()&&shelfIndex(b)>=0?"已订阅":extra);
        }
    }
    private final class Cell extends LinearLayout{
        final LinearLayout card=row(), text=col();
        final FrameLayout cover;
        final TextView main,byline,meta,side;
        final ProgressBar progress;
        Cell(boolean track){
            super(MainActivity.this);
            setOrientation(VERTICAL);
            setPadding(0,0,0,dp(track?4:8));
            card.setPadding(dp(11),dp(10),dp(11),dp(10));addView(card,size(-1,-2));
            cover=art(null,track?7:9,track?10:13);card.addView(cover,track?size(44,48):size(68,84));
            main=label("",track?15:16,INK,true);main.setMaxLines(2);
            byline=label("",13,SUB,false);meta=label("",12,GREEN,false);
            text.addView(main,size(-1,-2));text.addView(byline,gap(size(-1,21),0,3,0,0));
            text.addView(meta,gap(size(-1,19),0,2,0,0));
            progress=new ProgressBar(MainActivity.this,null,android.R.attr.progressBarStyleHorizontal);
            progress.setMax(1000);text.addView(progress,gap(size(-1,5),0,3,0,0));
            card.addView(text,gap(fill(-2),12,0,0,0));
            side=action("续听",GREEN,MINT,()->{});side.setFocusable(false);
            side.setPadding(0,0,0,0);card.addView(side,gap(size(52,38),6,0,0,0));
        }
        void progress(long pos,long duration){
            boolean show=pos>0 && duration>0;
            progress.setVisibility(show?VISIBLE:GONE);
            if(show)progress.setProgress((int)Math.min(1000,1000*pos/duration));
        }
        void book(Book b,int index){
            card.setBackground(rounded(WHITE,15));covers.bind(cover,b);
            boolean local=b.id.startsWith("local:"), subscribed=page==Page.SHELF, recent=page==Page.HISTORY;
            Listening.Entry e=mark(b);
            boolean saved=e.time>0||e.position>0||e.index>0;
            main.setText(b.title);
            main.setTextColor(INK);
            side.setVisibility((subscribed||recent)&&saved?VISIBLE:GONE);
            side.setOnClickListener(v->continueBook(b));
            byline.setVisibility(VISIBLE);
            byline.setText(recent&&!local&&!e.track.isEmpty()?e.track:b.byline());
            String amount=b.count>0?b.count+" 集":"有声书";
            String extra="";
            if(page==Page.HOME)extra=popular?"热播榜 "+(index+1):"推荐";
            else if(page==Page.SEARCH)extra=!b.available()?"暂无目录":shelfIndex(b)>=0?"已订阅":"可收听";
            int added=subscribed?b.count-prefs.getInt("seen_"+b.id,b.count):0;
            if(subscribed)extra=added>0?"更新 "+added+" 集":saved?"听至第 "+(e.index+1)+" 条":"尚未收听";
            meta.setTextColor(added>0?WARM:b.available()||local?GREEN:SUB);
            if(recent) {
                String date=android.text.format.DateUtils.isToday(e.time)?"今天":android.text.format.DateFormat.format("MM月dd日",e.time).toString();
                meta.setText(date+" "+android.text.format.DateFormat.format("HH:mm",e.time)+"    ·    "+asTime(e.position)+(e.duration>0?" / "+asTime(e.duration):""));
            }else meta.setText(amount+"    ·    "+extra);
            progress(recent||subscribed?e.position:0,e.duration);
        }
        void track(Track t,int index){
            boolean local=page==Page.LOCAL;
            Book b=local?Listening.local(t):selectedBook;
            covers.bind(cover,b);
            Listening.Entry e=mark(b);
            boolean saved=e.matches(index,t)&&(e.time>0||e.position>0||e.index>0);
            boolean current=active(b)&&(local||index==playback.player().getCurrentMediaItemIndex());
            long pos=current?playback.player().getCurrentPosition():saved?e.position:0;
            long length=current&&playback.player().getDuration()>0?playback.player().getDuration():saved&&e.duration>0?e.duration:t.seconds*1000L;
            card.setBackground(rounded(current?MINT:WHITE,12));main.setText(t.title);main.setTextColor(current?GREEN:INK);
            side.setVisibility(GONE);byline.setVisibility(GONE);
            String info=current?(playback.player().isPlaying()?"正在播放":"当前章节"):saved?"上次听到":local?"本地音频":"第 "+t.number+" 条";
            if(pos>0)info+="   ·   "+asTime(pos);
            if(length>0)info+=(pos>0?" / ":"   ·   ")+asTime(length);
            meta.setText(info);meta.setTextColor(current||saved?GREEN:SUB);progress(pos,length);
        }
    }
    private final class RowAdapter extends BaseAdapter{
        public int getCount(){
            if(page==Page.BROWSE)return topicBooks.size()+(topicNext>0?1:0);
            if(page==Page.ALBUM)return chapters.size();
            if(page==Page.LOCAL)return localTracks.size();
            return books().size()+(page==Page.HOME||page==Page.SEARCH&&nextPage>0?1:0);
        }
        public int getViewTypeCount(){return 5;}
        public int getItemViewType(int pos){
            if(page==Page.HOME && pos==0)return 2;
            if(page==Page.BROWSE)return pos==topicBooks.size()?3:4;
            if(page==Page.SEARCH && pos==searchResults.size())return 3;
            return page==Page.LOCAL||page==Page.ALBUM?1:0;
        }
        public Object getItem(int pos){
            if(page==Page.ALBUM)return chapters.get(realIndex(pos));
            if(page==Page.LOCAL)return localTracks.get(pos);
            int index=pos-(page==Page.HOME?1:0);
            return index<0||index>=books().size()?null:books().get(index);
        }
        public long getItemId(int pos){return pos;}
        public View getView(int pos,View convert,ViewGroup parent){
            int type=getItemViewType(pos);
            if(type==2)return homeHeader();
            if(type==4){
                BrowseCell cell=convert instanceof BrowseCell?(BrowseCell)convert:new BrowseCell();
                cell.bind(topicBooks.get(pos));return cell;
            }
            if(type==3){
                TextView more=label(page==Page.BROWSE?"更多专辑":"更多版本",15,GREEN,true);more.setGravity(Gravity.CENTER);
                more.setMinimumHeight(dp(56));return more;
            }
            Cell cell=convert instanceof Cell?(Cell)convert:new Cell(type==1);
            if(type==1)cell.track((Track)getItem(pos),page==Page.LOCAL?pos:realIndex(pos));
            else cell.book((Book)getItem(pos),page==Page.HOME?pos-1:pos);
            return cell;
        }
    }
}
