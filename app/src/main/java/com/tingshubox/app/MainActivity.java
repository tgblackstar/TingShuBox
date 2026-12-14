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
    private static final int BG=0xfff8fbfd, WHITE=Color.WHITE, INK=0xff191e21, SUB=0xff485054,
            GREEN=0xff0079ba, MINT=0xffd7e8f4, WARM=0xff237549, PALE=0xffebeff4;
    private LinearLayout spotlight;
    private int channel=2;
    private final List<Book> feed=new ArrayList<>(), later=new ArrayList<>();
    private View addButton;
    private TextView facts;
    private int cols(){return prefs.getInt("cols",3);}
    private static final String[] channels={"最新","热门","推荐","连载","评书"};
    private static final int PICK_AUDIO=7203;
    private enum Page { HOME, SHELF, HISTORY, LOCAL, SEARCH, ALBUM, TOPICS, BROWSE, DASH, LATER }
    private final List<Book> topicBooks=new ArrayList<>();
    private List<Book> selection;
    private Topics.Topic topic;
    private int part, topicNext, topicScroll, sourceRow, sourceY;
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
    private boolean loadingAlbum;
    private String pendingTrack = "";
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
    private BookList list;
    private SeekBar seekbar;
    private Glyph toggle;
    private final Glyph[] icons=new Glyph[5];
    private final TextView[] names=new TextView[5];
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
        downloadPrefs=AudioDownloads.prefs(this);
        restoreLocalFiles();
        refreshDownloads();
        prepareSelection();
        buildUi();
        show(Page.HOME);
        bound=bindService(new Intent(this,PlaybackService.class),connection,Context.BIND_AUTO_CREATE);
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},2701);
    }
    // Draw only during touch/fling, including on themes that suppress platform scrollbars.
    private final class BookList extends ListView {
        private final Paint thumb=new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean scrolling;
        private long idleAt=-1000;
        BookList(){super(MainActivity.this);setVerticalScrollBarEnabled(false);setSmoothScrollbarEnabled(true);}
        void moving(boolean active){
            if(scrolling==active)return;
            scrolling=active;
            if(!active)idleAt=SystemClock.uptimeMillis();
            invalidate();
        }
        void resetThumb(){scrolling=false;idleAt=-1000;invalidate();}
        @Override protected void dispatchDraw(Canvas canvas){
            super.dispatchDraw(canvas);
            long elapsed=SystemClock.uptimeMillis()-idleAt;
            if(!scrolling&&elapsed>=220)return;
            int range=computeVerticalScrollRange(),extent=computeVerticalScrollExtent();
            if(extent<=0||range<=extent)return;
            float height=getHeight(),length=Math.min(height,Math.max(dp(26),height*extent/range));
            float fraction=Math.max(0f,Math.min(1f,computeVerticalScrollOffset()/(float)(range-extent)));
            float y=(height-length)*fraction;
            thumb.setColor(0xff41474c);
            thumb.setAlpha(scrolling?135:Math.max(0,(int)(135*(1-elapsed/220f))));
            float right=getWidth()-dp(2);
            canvas.drawRoundRect(right-dp(4),y,right,y+length,dp(1),dp(1),thumb);
            if(!scrolling)postInvalidateOnAnimation();
        }
    }

    private static final int PREFETCH_ROWS = 40, STORY_LEAD = 80;
    private static final int MAX_SKIPPED_PAGES = 8;
    private final Map<Boolean,List<Book>> expandedLists = new java.util.HashMap<>();
    private final Map<Boolean,Long> expandedTimes = new java.util.HashMap<>();
    private String pagingError = "";
    private boolean feedMoved;
    private final StoryPager storyPager = new StoryPager();
    private long storyResumeAt, storyPrefetchAt;
    private static final String STORY_BOOKS="story_books_v2", STORY_STATE="story_state_v2", STORY_TIME="story_time_v2";
    private static final long STORY_TTL=24*3600_000L;
    private final List<Book> discoveredStories=new ArrayList<>();
    private boolean storiesReady;
    private int storyCacheGeneration;
    private ProgressBar storyProgress;

    private void rememberStories(List<Book> rows){
        Discovery.merge(discoveredStories,Topics.STORIES.filter(rows));
        if(discoveredStories.size()>500)discoveredStories.subList(0,discoveredStories.size()-500).clear();
        String state=storyPager.snapshot();
        List<Book> copy=new ArrayList<>(discoveredStories);
        int generation=storyCacheGeneration;
        fileTasks.execute(()->{
            String books=Listening.encode(copy);
            handler.post(()->{
                if(generation!=storyCacheGeneration)return;
                topicPrefs.edit().putString(STORY_BOOKS,books).putString(STORY_STATE,state)
                    .putLong(STORY_TIME,System.currentTimeMillis()).apply();
            });
        });
    }
    private void clearStories(){
        if(page==Page.HOME && channel==4 && fetching){api.cancel();fetching=false;}
        storyCacheGeneration++;
        discoveredStories.clear();
        storyPager.reset();
        storyResumeAt=storyPrefetchAt=0;
        if(feedChannel==4)onlinePage=storyPager.page();
        if(page==Page.HOME && channel==4)queuePage();
    }
    private final Runnable resumeStories = this::queuePage;

    private static List<Book> readSelection(android.content.res.AssetManager assets) {
        try (InputStream input = assets.open("selection.json");
             java.util.Scanner reader = new java.util.Scanner(input,"UTF-8")) {
            return Catalog275.parseBooks(new JSONObject(reader.useDelimiter("\\A").next()),true).books;
        } catch (Exception ignored) {
            return java.util.Collections.emptyList();
        }
    }

    private void prepareSelection() {
        android.content.res.AssetManager assets = getAssets();
        int generation=storyCacheGeneration;
        fileTasks.execute(() -> {
            List<Book> choices = readSelection(assets);
            List<Book> saved=Listening.read(topicPrefs,STORY_BOOKS);
            long age=System.currentTimeMillis()-topicPrefs.getLong(STORY_TIME,0);
            String state=age>=0 && age<STORY_TTL?topicPrefs.getString(STORY_STATE,null):null;
            handler.post(() -> {
                if (isDestroyed()) return;
                if (selection == null) selection = choices;
                if(generation==storyCacheGeneration && !storiesReady){
                    discoveredStories.addAll(saved);
                    storyPager.restore(state);
                    if(feedChannel==4)onlinePage=storyPager.page();
                }
                storiesReady=true;
                if (page == Page.HOME) queuePage();
            });
        });
    }

    private void refreshHome(boolean force) {
        if (channel == 4) {
            if (force) {
                api.cancel();
                fetching = false;
                resetPaging();
                storiesReady=true;
                storyPager.reset();
                onlinePage = storyPager.page();
                api.clearSearchCache();
                fetchMoreHome();
            }
            return;
        }
        if (!force && rankExpanded) return;
        long age = SystemClock.elapsedRealtime() - expandedTimes.getOrDefault(popular,0L);
        if (!force && expandedLists.containsKey(popular) && age < 900_000L) {
            acceptRank(expandedLists.get(popular),false);
            return;
        }
        fetching = true;
        api.expandedRank(popular,new Api275.Callback<Catalog275.Results>() {
            public void onSuccess(Catalog275.Results result) {
                expandedLists.put(popular,result.books);
                expandedTimes.put(popular,SystemClock.elapsedRealtime());
                acceptRank(result.books,true);
            }
            public void onError(String message) {
                fetching = false;
                rankExpanded = true;
                queuePage();
            }
        });
    }

    private void acceptRank(List<Book> rows,boolean save) {
        fetching = false;
        int size = Math.min(popular ? 10 : 20,rows.size());
        home.clear();
        home.addAll(rows.subList(0,size));
        if (save) {
            String key = popular ? "popular" : "picks";
            prefs.edit().putString(key,Listening.encode(home))
                    .putLong("sync_"+key,System.currentTimeMillis()).apply();
        }
        // Only replace the initial snapshot before the reader starts moving.
        if (!feedMoved && list.getFirstVisiblePosition() == 0 && !list.canScrollVertically(-1)) {
            populate();
            homeHeader();
            adapter.notifyDataSetChanged();
        }
        rankExpanded = true;
        // A late response may promote unseen books, never move rows already on screen.
        List<Book> waiting = new ArrayList<>(reserve);
        reserve.clear();
        addCandidates(rows);
        addCandidates(waiting);
        queuePage();
    }

    private void advanceHome() {
        if (feed.size() > 0 && list.getChildCount() == 0) return;
        int remaining = Math.max(0,feed.size()-1-list.getLastVisiblePosition());
        int threshold = pageLead(list.getChildCount());
        if (list.canScrollVertically(-1) || list.getFirstVisiblePosition() > 0) feedMoved = true;
        boolean needsRows = remaining <= threshold && (feedMoved || remaining <= 2);
        if (!extrasRead && selection != null && remaining + reserve.size() <= PREFETCH_ROWS) {
            useSelection();
        }
        if (needsRows && !reserve.isEmpty()) {
            showPagingHint("");
            feedMoved = true;
            appendBatch();
            return;
        }
        // The local selection already contains many stories. Wait for it before
        // spending a search request, and only fill the actual scrolling window.
        int onlineLead = channel == 4 ? Math.max(STORY_LEAD,threshold) : PREFETCH_ROWS;
        if (rankExpanded && extrasRead && !fetching && !pausedPaging && onlinePage > 0
                && remaining + reserve.size() <= onlineLead) {
            long ready=remaining+reserve.size()>=16 ? Math.max(storyResumeAt,storyPrefetchAt) : storyResumeAt;
            long delay=ready-SystemClock.uptimeMillis();
            if(channel==4 && delay>0){
                list.removeCallbacks(resumeStories);
                list.postDelayed(resumeStories,delay);
            }else fetchMoreHome();
        }
        boolean atEnd=remaining<=1 && reserve.isEmpty();
        storyProgress.setVisibility(channel==4 && atEnd && onlinePage>0 && !pausedPaging ? View.VISIBLE:View.GONE);
        if (remaining <= 2 && reserve.isEmpty() && extrasRead && rankExpanded) {
            if (pausedPaging) {
                showPagingHint(pagingError+"，点此继续加载");
                hint.setOnClickListener(v -> retryPaging());
            } else if (onlinePage == 0) showPagingHint(channel==4?"当前书源已收录 "+feed.size()+" 部评书":"已显示全部可用书目");

        } else if (status.getVisibility() == View.VISIBLE) showPagingHint("");
    }

    private void showPagingHint(String text) {
        if (TextUtils.equals(hint.getText(),text)) return;
        hint.setOnClickListener(null);
        hint.setText(text);
        status.setVisibility(text.isEmpty()?View.GONE:View.VISIBLE);
    }

    private void fetchMoreHome() {
        int request = onlinePage;
        fetching = true;
        api.search(channel == 4 ? storyPager.keyword() : "小说",request,new Api275.Callback<Catalog275.Results>() {
            public void onSuccess(Catalog275.Results result) {
                fetching = false;
                int before = reserve.size();
                addCandidates(result.books);
                if(channel==4){
                    boolean added=reserve.size()>before;
                    storyPager.accept(result,added);
                    onlinePage=storyPager.page();
                    rememberStories(result.books);
                    // No extra 13-second sleep for an empty page. SearchPages
                    // enforces the shared minimum interval and server backoff.
                    storyPrefetchAt=added?SystemClock.uptimeMillis()+13000:0;
                }else onlinePage = result.more ? request+1 : 0;
                appended(before,reserve.size());
            }
            public void onError(String error) {
                pageFailed(error);
            }
        });
    }

    private boolean pageQueued,pausedPaging,started;
    private int emptyPages,feedChannel=-1,onlinePage;
    private boolean rankExpanded,extrasRead;
    private final ArrayList<Book> reserve=new ArrayList<>();
    private static int pageLead(int visible) {
        return Math.max(12,2*visible);
    }
    private final Runnable loadNearEnd = () -> {
        pageQueued = false;
        if (!started || !pagedScreen()) return;
        if (page == Page.HOME) {
            advanceHome();
            return;
        }
        int count = adapter.getCount();
        if (count > 0 && list.getChildCount() == 0) return;
        int remaining = Math.max(0,count-1-list.getLastVisiblePosition());
        int next = page == Page.SEARCH ? nextPage : topicNext;
        if (next <= 0 || fetching) return;
        if (pausedPaging) {
            if (remaining <= 2) {
                showPagingHint(pagingError+"，点此继续加载");
                hint.setOnClickListener(v -> retryPaging());
            }
            return;
        }
        if (remaining > pageLead(list.getChildCount())) return;
        if (page == Page.SEARCH) fetchPage(next);
        else fetchTopic(next);
    };
    private void retryPaging() {
        if (!pausedPaging) return;
        pausedPaging = false;
        emptyPages = 0;
        showPagingHint("");
        queuePage();
    }
    private boolean pagedScreen(){return page==Page.HOME||page==Page.BROWSE||page==Page.SEARCH;}
    private void queuePage(){
        if(pageQueued||!started||!pagedScreen())return;
        pageQueued=true;
        list.postOnAnimation(loadNearEnd);
    }
    private void resetPaging(){
        list.removeCallbacks(resumeStories);storyResumeAt=storyPrefetchAt=0;
        list.removeCallbacks(loadNearEnd);pageQueued=false;emptyPages=0;pausedPaging=false;
        pagingError="";
    }
    private void appended(int before,int after){
        if (after > before) queueCoverWindow();
        emptyPages=after>before?0:emptyPages+1;
        boolean more = page==Page.HOME ? onlinePage>0 : page==Page.SEARCH ? nextPage>0 : topicNext>0;
        if(page==Page.HOME && channel==4 && more && emptyPages>=3){
            // Seeded and cached pages may contain no new rows. Yield rather than
            // declaring the entire channel exhausted or spinning through the cache.
            storyResumeAt=Math.max(storyResumeAt,SystemClock.uptimeMillis()+2500);
            emptyPages=0;
        }else if(more && emptyPages>=MAX_SKIPPED_PAGES){
            pausedPaging=true;
            pagingError="连续多页无新增";
        }
        queuePage();
    }
    private void pageFailed(String error){
        fetching=false;
        pausedPaging=true;
        pagingError=error;
        queuePage();
    }
    private void resetFeed(){
        feedMoved=false;
        if(channel==4 && !storiesReady){
            storyPager.reset();
            if(selection!=null)storiesReady=true;
        }
        feedChannel=channel;reserve.clear();rankExpanded=channel==4;extrasRead=false;
        onlinePage=channel==4?storyPager.page():1;
        emptyPages=0;pausedPaging=false;
    }
    private void addCandidates(List<Book> batch){
        List<Book> eligible=new ArrayList<>();
        for(Book b:batch){
            if(!Discovery.onHome(b,channel))continue;
            if(channel==3&&metrics.get(b).state(b)!=BookStats.ONGOING)continue;
            eligible.add(b);
        }
        if(Discovery.merge(feed,reserve,eligible))adapter.notifyDataSetChanged();
        if(channel==0)reserve.sort((x,y)->metrics.get(y).last.compareTo(metrics.get(x).last));
        // Page data may arrive after the finger stops. Don't wait for another scroll event.
        queueCoverWindow();
    }
    private void appendBatch(){
        int before=feed.size(),n=Math.min(20,reserve.size());
        feed.addAll(reserve.subList(0,n));reserve.subList(0,n).clear();
        if(n>0){
            if(before==0)homeHeader();
            adapter.notifyDataSetChanged();
        }
        queuePage();
    }
    private void useSelection(){
        extrasRead=true;
        List<Book> choices=new ArrayList<>(selection);
        if(channel==4){
            choices.addAll(home);
            choices.addAll(discoveredStories);
            choices.addAll(searchResults);
            choices.addAll(shelf);
            for(Topics.Topic group:Topics.ALL)if(group.storytelling)
                for(int i=0;i<group.terms.length;i++)if(topicPrefs.contains(group.key(i)))
                    choices.addAll(Listening.read(topicPrefs,group.key(i)));
            choices.addAll(Listening.read(topicPrefs,Topics.STORIES.key(0)));
            choices.removeIf(b->!Discovery.onHome(b,4));
            choices.sort((x,y)->Long.compare(metrics.get(y).plays,metrics.get(x).plays));
        }
        if(channel==1)choices.sort((a,b)->Long.compare(metrics.get(b).plays,metrics.get(a).plays));
        addCandidates(choices);
    }
    private int lastCoverRow;
    private long lastRowChange, fastUntil;
    private boolean backwards, coverFrameQueued;
    private void queueCoverWindow() {
        if (!started || coverFrameQueued) return;
        coverFrameQueued = true;
        list.postOnAnimation(warmCovers);
    }
    private final Runnable warmCovers = () -> {
        coverFrameQueued = false;
        if (!started || list.getChildCount() == 0) return;
        if (!pagedScreen() && page != Page.SHELF && page != Page.HISTORY
                && page != Page.LATER && page != Page.DASH) return;
        int columns = page == Page.SHELF ? cols() : 1;
        int first = list.getFirstVisiblePosition();
        long now = SystemClock.uptimeMillis();
        int delta = first - lastCoverRow;
        if (delta != 0) {
            backwards = delta < 0;
            if (Math.abs(delta) > 1 || (lastRowChange != 0 && now-lastRowChange < 180))
                fastUntil = now + 450;
            lastRowChange = now;
            lastCoverRow = first;
        }
        covers.prefetch(books(),page == Page.HOME ? reserve : java.util.Collections.emptyList(),
                first*columns,(list.getLastVisiblePosition()+1)*columns,backwards,now < fastUntil);
    };

    private void resetCoverWindow() {
        list.removeCallbacks(warmCovers);
        coverFrameQueued = backwards = false;
        lastCoverRow = 0;
        lastRowChange = fastUntil = 0;
        covers.prefetch(java.util.Collections.emptyList(),0,0,false);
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
        searchRow=row();searchRow.setBackground(rounded(PALE,8));
        LinearLayout topicsButton=row();
        topicsButton.setGravity(Gravity.CENTER);
        topicsButton.setBackground(rounded(GREEN,8));
        topicsButton.setOnClickListener(v->enterTopics());
        topicsButton.addView(new Glyph(this,Glyph.TOPICS,WHITE,null),size(19,20));
        topicsButton.addView(label("分类",14,WHITE,true),gap(size(-2,38),4,0,0,0));
        searchRow.addView(topicsButton,gap(size(64,34),0,0,10,0));
        searchInput=new EditText(this);
        searchInput.setTextColor(INK);searchInput.setTextSize(17);searchInput.setSingleLine();
        searchInput.setBackground(null);searchInput.setPadding(0,0,0,0);
        searchInput.setHint("请输入关键字…");searchInput.setHintTextColor(0xff999fa6);
        searchInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchInput.setOnEditorActionListener((v,a,e)->{
            if(a!=EditorInfo.IME_ACTION_SEARCH)return false;
            doSearch();return true;
        });
        searchRow.addView(searchInput,fill(34));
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
        searchRow.addView(clear,size(32,34));
        searchRow.addView(action("搜索",INK,MINT,this::doSearch),size(52,34));
        root.addView(searchRow,gap(size(-1,34),12,0,12,2));
        spotlight=col();root.addView(spotlight,size(-1,-2));
        status=row();status.setPadding(dp(18),0,dp(16),0);
        hint=label("",13,SUB,false);hint.setMaxLines(2);
        status.addView(hint,gap(fill(-2),6,4,0,4));root.addView(status,size(-1,-2));
        list=new BookList();list.setDivider(null);list.setCacheColorHint(Color.TRANSPARENT);
        list.setPadding(dp(14),0,dp(14),dp(6));list.setClipToPadding(false);
        list.setAdapter(adapter);list.setOnItemClickListener((p,v,i,id)->tap(i));
        list.setOnItemLongClickListener((p,v,i,id)->longPress(i));
        list.setOnScrollListener(new AbsListView.OnScrollListener(){
            public void onScroll(AbsListView view,int first,int visible,int total){
                if (visible > 0) queueCoverWindow();
                int lead=page==Page.HOME?Math.max(channel==4?STORY_LEAD:PREFETCH_ROWS,pageLead(visible)):pageLead(visible);
                if(visible>0&&first+visible>=total-lead)queuePage();
            }
            public void onScrollStateChanged(AbsListView view,int state){
                list.moving(state!=SCROLL_STATE_IDLE);
                if(page==Page.HOME && state!=SCROLL_STATE_IDLE)feedMoved=true;
                if(state==SCROLL_STATE_TOUCH_SCROLL && !list.canScrollVertically(1))retryPaging();
                queuePage();
                if(state==SCROLL_STATE_IDLE && page==Page.BROWSE && !fetching && !loadingStats)
                    requestStats();
            }
        });
        resultArea=new FrameLayout(this);
        resultArea.addView(list,-1,-1);
        storyProgress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        storyProgress.setIndeterminate(true);
        storyProgress.setVisibility(View.GONE);
        resultArea.addView(storyProgress,new FrameLayout.LayoutParams(-1,dp(4),Gravity.BOTTOM));
        browseEmpty=label("",14,SUB,false);
        browseEmpty.setGravity(Gravity.CENTER);browseEmpty.setMaxLines(3);
        browseEmpty.setPadding(dp(20),0,dp(20),0);
        browseEmpty.setVisibility(View.GONE);
        resultArea.addView(browseEmpty,-1,-1);
        root.addView(resultArea,new LinearLayout.LayoutParams(-1,0,1));
        list.setOnTouchListener(new View.OnTouchListener(){
            float down;
            public boolean onTouch(View v,MotionEvent event){
                if(event.getActionMasked()==MotionEvent.ACTION_DOWN)down=event.getY();
                if(event.getActionMasked()==MotionEvent.ACTION_UP&&down-event.getY()>dp(12)){
                    if(!list.canScrollVertically(1))retryPaging();
                    queuePage();
                }
                return false;
            }
        });
        directory=new ScrollView(this);
        directory.setVerticalScrollBarEnabled(true);directory.setScrollbarFadingEnabled(true);
        directory.setScrollBarDefaultDelayBeforeFade(100);directory.setScrollBarFadeDuration(220);
        directory.setVisibility(View.GONE);
        root.addView(directory,new LinearLayout.LayoutParams(-1,0,1));
        buildPlayer();
        addButton=icon(Glyph.ADD,"添加播客",()->show(Page.HOME));
        addButton.setBackground(rounded(MINT,16));addButton.setElevation(dp(5));
        FrameLayout.LayoutParams fab=new FrameLayout.LayoutParams(dp(56),dp(56),Gravity.BOTTOM|Gravity.END);
        fab.setMargins(0,0,dp(16),dp(16));resultArea.addView(addButton,fab);
        nav=row();nav.setBackgroundColor(PALE);
        String[] tabs={"添加","订阅","主页","下载","更多"};
        int[] symbols={Glyph.ADD,Glyph.SHELF,Glyph.HOME,Glyph.DOWNLOAD,Glyph.MORE};
        Page[] targets={Page.HOME,Page.SHELF,Page.DASH,Page.LOCAL};
        for(int i=0;i<5;i++){
            int index=i;
            LinearLayout cell=col();cell.setGravity(Gravity.CENTER);
            icons[i]=icon(symbols[i],tabs[i],null);names[i]=label(tabs[i],11,SUB,false);
            names[i].setGravity(Gravity.CENTER);
            cell.addView(icons[i],size(62,31));cell.addView(names[i],size(-1,20));
            cell.setOnClickListener(v->{if(index==4)moreMenu();else show(targets[index]);});nav.addView(cell,fill(62));
        }
        root.addView(nav,size(-1,62));
        for(int i=0;i<3;i++)if(!prefs.getBoolean("nav"+i,true))nav.getChildAt(i+1).setVisibility(View.GONE);
    }
    private void buildPlayer(){
        playerCard=col();playerCard.setBackground(rounded(0xffd3dce1,22));
        playerCard.setPadding(0,0,dp(6),0);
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
        speed=action("1.0×",INK,Color.TRANSPARENT,()->{if(playback!=null)playback.cycleSpeed();updatePlayer();});
        speed.setPadding(0,0,0,0);speed.setTextSize(12);bar.addView(speed,size(44,44));
        bar.addView(icon(Glyph.PREV,"上一集",()->{if(playback!=null)playback.previous();}),size(36,44));
        toggle=icon(Glyph.PLAY,"播放",()->{if(playback!=null)playback.toggle();updatePlayer();});
        toggle.recolor(Color.BLACK);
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
        seekbar.setThumb(null);seekbar.setPadding(0,0,0,0);playerCard.addView(seekbar,size(-1,5));playerCard.setVisibility(View.GONE);
        root.addView(playerCard,gap(size(-1,-2),14,2,14,0));
    }
    private void status(boolean loading,String text) {
        fetching=loading;
        boolean showMessage=!loading && page!=Page.BROWSE && !text.isEmpty();
        status.setVisibility(showMessage?View.VISIBLE:View.GONE);
        hint.setOnClickListener(null);
        hint.setText(showMessage?text:"");
    }
    private void show(Page target) {
        hideKeyboard();api.cancel();metrics.cancel();loadingStats=false;status(false,"");
        boolean restoreFeed=target==Page.HOME&&feedChannel==channel&&page!=Page.HOME&&!feed.isEmpty();
        resetCoverWindow();
        storyProgress.setVisibility(View.GONE);
        resetPaging();list.resetThumb();page=target;
        spotlight.removeAllViews();
        addButton.setVisibility(page==Page.SHELF?View.VISIBLE:View.GONE);
        int pad=dp(page==Page.SHELF?0:page==Page.ALBUM?0:8);
        list.setPadding(pad,0,pad,page==Page.SHELF?dp(80):0);
        list.setDivider(page==Page.ALBUM?new ColorDrawable(0xffd9dfe2):null);
        list.setDividerHeight(page==Page.ALBUM?dp(1):0);
        nav.setVisibility(target==Page.BROWSE||page==Page.ALBUM?View.GONE:View.VISIBLE);
        header.removeAllViews();
        resultArea.setVisibility(page==Page.TOPICS?View.GONE:View.VISIBLE);
        browseEmpty.setVisibility(View.GONE);
        directory.setVisibility(page==Page.TOPICS?View.VISIBLE:View.GONE);
        searchRow.setVisibility(page==Page.HOME||page==Page.SEARCH?View.VISIBLE:View.GONE);
        int active=page==Page.SHELF?1:page==Page.DASH?2:page==Page.LOCAL?3:page==Page.HISTORY||page==Page.LATER?4:0;
        for(int i=0;i<5;i++){
            int color=active==i?INK:SUB;
            names[i].setTextColor(color);names[i].setTypeface(active==i?Typeface.DEFAULT_BOLD:Typeface.DEFAULT);icons[i].recolor(color);
            icons[i].setBackground(rounded(active==i?0xffd3dce1:PALE,16));
        }
        LinearLayout top=row();
        boolean back=page==Page.ALBUM||page==Page.SEARCH||page==Page.TOPICS||page==Page.BROWSE;
        top.setPadding(dp(back?6:17),0,dp(12),0);
        if(back)top.addView(icon(Glyph.BACK,"返回",this::onBackPressed),size(42,44));
        String[] headings={"添加播客","订阅","播放历史","下载","搜索结果","专辑详情","全部分类",topic==null?"":topic.label,"主页","稍后再听"};
        top.addView(label(headings[page.ordinal()],22,INK,false),fill(52));
        header.addView(top,size(-1,56));
        switch(page){
            case TOPICS:topicDirectory(top);break;
            case BROWSE:topicToolbar();break;
            case HOME:
                searchInput.setText("");
                top.addView(icon(Glyph.CHATS,"使用说明",this::about),size(44,44));
                top.addView(icon(Glyph.SHARE,"分享",()->share("听书盒子 https://github.com/tgblackstar/TingShuBox")),size(40,44));
                popular=channel==1;
                if(restoreFeed){
                    homeHeader();
                    refreshHome(false);
                }
                else{readHome();populate();homeHeader();refreshHome(false);}
                break;
            case DASH:
                readHistory();top.addView(icon(Glyph.HISTORY,"播放历史",()->show(Page.HISTORY)),size(44,44));
                if(history.isEmpty())status(false,"播放过的作品会显示在这里");
                else header.addView(action("继续听  "+history.get(0).shortTitle(),GREEN,MINT,()->continueBook(history.get(0))),gap(size(-1,48),10,0,10,8));
                break;
            case LATER:
                later.clear();later.addAll(Listening.read(prefs,"later"));
                if(later.isEmpty())status(false,"点专辑详情中的星标添加作品");break;
            case SEARCH:
                searchInput.setText(lastQuery);
                searchInput.setSelection(searchInput.length());
                resultCount=label(searchResults.isEmpty()?"":searchResults.size()+" 个版本",13,SUB,false);
                top.addView(resultCount,size(-2,40));
                if(!lastQuery.isEmpty() && searchResults.isEmpty())status(false,"未找到匹配作品，试试其他关键词");
                break;
            case SHELF:
                top.addView(icon(Glyph.SEARCH,"搜索订阅",this::findShelf),size(44,44));
                top.addView(icon(Glyph.REFRESH,"检查更新",this::checkUpdates),size(44,44));
                top.addView(icon(Glyph.SHARE,"分享订阅",()->share(namesOf(shelf))),size(44,44));
                top.addView(icon(Glyph.MORE,"封面列数",this::columns),size(32,44));
                if(shelf.isEmpty())status(false,"还没订阅作品。在专辑详情点「订阅」就能加入这里。");
                break;
            case HISTORY:
                readHistory();
                clearHistory=action("清空",GREEN,MINT,()->confirmForget(null));
                top.addView(clearHistory,size(-2,38));historyHint();break;
            case LOCAL:
                top.addView(icon(Glyph.DOWNLOAD,"系统下载",()->startActivity(new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS))),size(42,42));
                top.addView(action("＋ 导入音频",WHITE,GREEN,this::pickAudio),size(-2,38));
                LinearLayout storage=row();
                storageSummary=label("",13,SUB,false);
                storage.addView(storageSummary,fill(40));
                manageButton=action("批量删除",INK,PALE,this::manageDownloads);
                storage.addView(manageButton,size(-2,36));
                header.addView(storage,gap(size(-1,44),16,0,16,4));
                refreshDownloads();
                break;
            case ALBUM:
                header.removeAllViews();
                albumHeader();break;
        }
        adapter.notifyDataSetChanged();list.setSelection(0);queuePage();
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
        if(selection==null)selection=readSelection(getAssets());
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
        mergeBooks(allTopicBooks,topic.filter(Listening.read(topicPrefs,key)));
        boolean cached=!allTopicBooks.isEmpty();
        if(!cached || topic.all())mergeBooks(allTopicBooks,localSelection());
        if(cached)topicNext=topicPrefs.getInt(key+"_next",0);
        show(Page.BROWSE);
        if(!topic.unclassified()&&(!cached||System.currentTimeMillis()-topicPrefs.getLong(key+"_time",0)>900000L))fetchTopic(1);
        else requestStats();
    }
    private static void mergeBooks(List<Book> dest,List<Book> extra){
        Discovery.merge(dest,extra);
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
        resetPaging();showPagingHint("");sortMode=order;statusMode=state;
        metrics.cancel();loadingStats=false;
        topicToolbar();
        list.setSelection(0);
        if(!fetching){requestStats();queuePage();}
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
        Glyph reload=icon(Glyph.REFRESH,"刷新分类",()->{if(!fetching){api.invalidateSearch(topic.terms[part]);fetchTopic(1);}});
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
        if(requested==1){
            resetPaging();
            showPagingHint("");
        }
        int previous=topicBooks.size();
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
                    if(batch.isEmpty())mergeBooks(allTopicBooks,localSelection());
                }
                mergeBooks(allTopicBooks,batch);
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
                appended(previous,topicBooks.size());
            }
            public void onError(String error){
                if(requested>1)pageFailed(error);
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
    private void checkUpdates(){
        if(fetching || shelf.isEmpty())return;
        status(true,"");
        ArrayList<Book> checking=new ArrayList<>(shelf);checking.removeIf(b->!prefs.getBoolean("syncBook"+b.id,true));
        if(checking.isEmpty()){status(false,"没有开启更新的订阅");return;}
        api.checkSubscriptions(checking,new Api275.Callback<Map<String,Integer>>(){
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
        follow.setText(subscribed?"已订阅":"订阅");
        follow.setBackground(rounded(GREEN,16));
        follow.setTextColor(WHITE);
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
        int before=searchResults.size();status(true,"");
        api.search(lastQuery,requested,new Api275.Callback<Catalog275.Results>(){
            public void onSuccess(Catalog275.Results r){
                mergeBooks(searchResults,r.books);
                nextPage=r.more?requested+1:0;
                status(false,searchResults.isEmpty()?"未找到匹配作品，试试其他关键词":"");
                resultCount.setText(searchResults.size()+" 个版本");
                adapter.notifyDataSetChanged();appended(before,searchResults.size());
            }
            public void onError(String e){if(requested>1)pageFailed(e);else status(false,"搜索失败，"+e);}
        });
    }
    private void albumHeader(){
        Book b=selectedBook;
        FrameLayout hero=new FrameLayout(this);hero.setBackground(rounded(INK,12));hero.setClipToOutline(true);
        FrameLayout backdrop=art(b,0,18);
        if(Build.VERSION.SDK_INT>=31)backdrop.setRenderEffect(RenderEffect.createBlurEffect(22,22,Shader.TileMode.CLAMP));
        hero.addView(backdrop,-1,-1);
        LinearLayout layer=col();layer.setBackgroundColor(0xa9000000);
        LinearLayout bar=row();
        bar.addView(new Glyph(this,Glyph.CLEAR,WHITE,"关闭"),size(46,44));
        bar.getChildAt(0).setOnClickListener(v->onBackPressed());
        bar.addView(new View(this),fill(1));
        bar.addView(whiteIcon(Glyph.SHARE,"分享",()->share(b.title)),size(44,44));
        bar.addView(whiteIcon(Glyph.REFRESH,"刷新目录",()->loadAlbum(b,false,true)),size(44,44));
        layer.addView(bar,size(-1,44));
        LinearLayout line=row();line.addView(art(b,6,16),gap(size(94,94),15,0,12,0));
        LinearLayout right=col();TextView title=label(b.title,15,WHITE,true);title.setMaxLines(2);
        right.addView(title,size(-1,44));
        LinearLayout sub=row();
        sub.addView(label("状态："+BookStats.BADGE[metrics.get(b).state(b)],13,WHITE,false),fill(32));
        follow=action("",WHITE,GREEN,()->subscribe(selectedBook));followLabel();
        sub.addView(follow,size(80,29));right.addView(sub,size(-1,36));
        LinearLayout controls=row();
        controls.addView(whiteIcon(Glyph.INFO,"专辑信息",()->info(selectedBook)),fill(42));
        controls.addView(whiteIcon(Glyph.TOPICS,"跳转选集",this::jump),fill(42));
        controls.addView(whiteIcon(Glyph.GEAR,"播客设置",()->settings(true)),fill(42));
        TextView sort=action(reverse?"↓":"↑",WHITE,0,()->{});sort.setTextSize(22);sort.setContentDescription("切换顺序");
        sort.setOnClickListener(v->{reverse=!reverse;sort.setText(reverse?"↓":"↑");adapter.notifyDataSetChanged();list.setSelection(0);});
        controls.addView(sort,fill(42));controls.addView(whiteIcon(Glyph.STAR,"稍后再听",()->star(selectedBook)),fill(42));
        right.addView(controls,size(-1,42));line.addView(right,gap(fill(-2),0,0,12,0));layer.addView(line,size(-1,-2));
        hero.addView(layer,-1,-2);header.addView(hero,size(-1,-2));
        facts=label("",13,INK,false);facts.setMaxLines(4);facts.setLineSpacing(dp(4),1);facts.setOnClickListener(v->info(selectedBook));updateFacts();
        if(getResources().getConfiguration().screenHeightDp>480)header.addView(facts,gap(size(-1,-2),16,12,16,0));
        LinearLayout tools=row();
        order=action("共 "+b.count+" 集  ▾",INK,BG,this::jump);
        order.setGravity(Gravity.CENTER_VERTICAL);tools.addView(order,fill(42));
        tools.addView(action("定位",GREEN,BG,this::locate),size(-2,42));
        resume=action("开始听",GREEN,BG,()->{
            if(active(selectedBook)){continueBook(selectedBook);locate();return;}
            if(!chapters.isEmpty())startAlbumAt(Math.max(0,mark(selectedBook).resolve(chapters)));
        });
        tools.addView(resume,size(-2,42));header.addView(tools,gap(size(-1,42),6,0,6,0));
    }
    private Glyph whiteIcon(int symbol,String desc,Runnable fn){
        Glyph g=icon(symbol,desc,fn);g.recolor(WHITE);return g;
    }
    private String description(Book b){
        String date=metrics.get(b).last;
        return "分类："+genre(b)+(date.isEmpty()?"":"       更新："+date.substring(0,Math.min(10,date.length())).replace('-','/'))+
            "\n作者："+(b.author.isEmpty()?"佚名":b.author)+"      播音："+(b.teller.isEmpty()?"未知":b.teller)+(b.intro.isEmpty()?"":"\n简介："+b.intro);
    }
    private void albumHeaderRefresh(){header.removeAllViews();albumHeader();}
    private void updateFacts(){facts.setText(description(selectedBook));}
    private void info(Book b){new AlertDialog.Builder(this).setTitle(b.title).setMessage(description(b)+"\n集数："+b.count).setPositiveButton("关闭",null).show();}
    private static final int PICK_FOLDER = 7204;
    private final Map<String,AudioDownloads.Item> downloads = new java.util.LinkedHashMap<>();
    private final java.util.concurrent.ExecutorService fileTasks = java.util.concurrent.Executors.newSingleThreadExecutor();
    private SharedPreferences downloadPrefs;
    private TextView storageSummary, directoryLabel, manageButton;
    private boolean deleting;

    private void download(Track track) {
        String title = selectedBook.shortTitle()+" "+track.title;
        boolean mobile = prefs.getBoolean("mobile",true);
        Context app = getApplicationContext();
        fileTasks.execute(() -> {
            String result = AudioDownloads.enqueue(app,track,title,mobile);
            handler.post(() -> { if (!isDestroyed()) message(result); });
        });
    }

    private String fileSize(long bytes) {
        return android.text.format.Formatter.formatFileSize(this,bytes);
    }

    private final SharedPreferences.OnSharedPreferenceChangeListener downloadListener = (sp,key) -> {
        if (!deleting && (key == null || key.startsWith(AudioDownloads.PREFIX))) refreshDownloads();
    };

    private void refreshDownloads() {
        localTracks.removeIf(t -> downloads.containsKey(t.sourceUri));
        downloads.clear();
        long total = 0;
        int waiting = 0, failed = 0, blocked = 0;
        for (AudioDownloads.Item item : AudioDownloads.items(downloadPrefs)) {
            if (AudioDownloads.WAITING.equals(item.state)) waiting++;
            if (AudioDownloads.FAILED.equals(item.state)) failed++;
            if (AudioDownloads.BLOCKED.equals(item.state)) blocked++;
            if (!AudioDownloads.READY.equals(item.state)) continue;
            downloads.put(item.uri,item);
            localTracks.add(new Track(localTracks.size()+1,item.title,item.uri));
            total += item.bytes;
        }
        if (page != Page.LOCAL || storageSummary == null) return;
        String summary = "已下载 "+downloads.size()+" 集 · "+fileSize(total);
        if (waiting > 0) summary += "    下载中 "+waiting;
        storageSummary.setText(summary);
        manageButton.setEnabled(!downloads.isEmpty() && !deleting);
        manageButton.setAlpha(manageButton.isEnabled()?1f:0.45f);
        if (blocked > 0) status(false,blocked+" 集保存失败，检查原目录权限或空间后点此重试");
        else if (failed > 0) status(false,failed+" 集下载失败，请在专辑页重新下载");
        else status(false,localTracks.isEmpty() && waiting == 0 ? "可在专辑页下载，也可导入手机中的音频。" : "");
        hint.setOnClickListener(blocked > 0 ? v -> {
            AudioDownloads.schedule(this);
            message("正在重试保存");
        } : null);
        adapter.notifyDataSetChanged();
    }

    private void manageDownloads() {
        List<AudioDownloads.Item> items = new ArrayList<>(downloads.values());
        if (items.isEmpty() || deleting) return;
        String[] labels = new String[items.size()];
        boolean[] selected = new boolean[items.size()];
        for (int i=0; i<items.size(); i++) {
            AudioDownloads.Item item = items.get(i);
            labels[i] = item.title+"\n"+fileSize(item.bytes);
        }
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("选择要删除的下载")
                .setMultiChoiceItems(labels,selected,(d,i,on) -> selected[i]=on)
                .setNeutralButton("全选",null).setNegativeButton("取消",null)
                .setPositiveButton("删除",null).show();
        dialog.getButton(DialogInterface.BUTTON_NEUTRAL).setOnClickListener(v -> {
            boolean all = true;
            for (boolean checked : selected) all &= checked;
            for (int i=0; i<selected.length; i++) {
                selected[i] = !all;
                dialog.getListView().setItemChecked(i,!all);
            }
            ((TextView)v).setText(all?"全选":"取消全选");
        });
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(v -> {
            List<AudioDownloads.Item> chosen = new ArrayList<>();
            for (int i=0; i<selected.length; i++) if (selected[i]) chosen.add(items.get(i));
            if (chosen.isEmpty()) { message("请选择音频"); return; }
            dialog.dismiss();
            confirmDelete(chosen);
        });
    }

    private void confirmDelete(List<AudioDownloads.Item> items) {
        if (deleting) { message("正在删除，请稍候"); return; }
        long total = 0;
        for (AudioDownloads.Item item : items) total += item.bytes;
        String detail = items.size()==1 ? items.get(0).title+"\n"+AudioDownloads.directoryName(items.get(0).tree)
                : "选中的 "+items.size()+" 集";
        new AlertDialog.Builder(this).setTitle("删除音频文件？")
                .setMessage(detail+"\n共 "+fileSize(total)+"，将删除实际文件及对应的本地播放记录。此操作无法撤销。")
                .setNegativeButton("取消",null).setPositiveButton("删除",(dialog,which) -> {
                    deleting = true;
                    refreshDownloads();
                    Context app = getApplicationContext();
                    fileTasks.execute(() -> {
                        java.util.Set<String> removed = new java.util.HashSet<>();
                        for (AudioDownloads.Item item : items) {
                            if (AudioDownloads.delete(app,item)) removed.add(item.uri);
                        }
                        handler.post(() -> {
                            deleting = false;
                            if (playback != null && bound) playback.removeLocal(removed);
                            for (String uri : removed) Listening.forget(prefs,"local:"+uri);
                            if (isDestroyed()) return;
                            refreshDownloads();
                            updatePlayer();
                            int failures = items.size()-removed.size();
                            message("已删除 "+removed.size()+" 个文件"+(failures==0?"":"，"+failures+" 个失败，请检查目录权限"));
                        });
                    });
                }).show();
    }

    private String directoryText() {
        return AudioDownloads.directoryName(downloadPrefs.getString(AudioDownloads.DIRECTORY,""));
    }

    private void directoryOptions() {
        new AlertDialog.Builder(this).setTitle("默认下载路径")
                .setMessage(directoryText()+"\n\n更改后仅影响新下载。请选择可写的子文件夹。")
                .setNegativeButton("取消",null).setNeutralButton("恢复默认",(d,w) -> setDirectory(""))
                .setPositiveButton("选择文件夹",(d,w) -> {
                    Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                    pick.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                            | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
                    try { startActivityForResult(pick,PICK_FOLDER); }
                    catch (ActivityNotFoundException e) { message("系统文件夹选择器不可用"); }
                }).show();
    }

    private void setDirectory(String tree) {
        downloadPrefs.edit().putString(AudioDownloads.DIRECTORY,tree).apply();
        if (directoryLabel != null) directoryLabel.setText(directoryText());
        message("新下载将保存到 "+directoryText());
    }

    private void acceptFolder(Uri tree) {
        try {
            int flags = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
            getContentResolver().takePersistableUriPermission(tree,flags);
            String column = android.provider.DocumentsContract.Document.COLUMN_FLAGS;
            try (Cursor c = getContentResolver().query(AudioDownloads.folder(tree),new String[]{column},null,null,null)) {
                if (c == null || !c.moveToFirst() ||
                        (c.getInt(0) & android.provider.DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE)==0) {
                    message("该目录不可写，请重新选择"); return;
                }
            }
            setDirectory(tree.toString());
        } catch (RuntimeException e) { message("无法保存文件夹权限，请重新选择"); }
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
        loadAlbum(b,autoResume,false);
    }
    private void loadAlbum(Book b,boolean autoResume,boolean refresh){
        if(!b.available()){message("这个版本暂无公开目录，请选择其他版本");return;}
        if(page!=Page.ALBUM){
            origin=page;returnIndex=list.getFirstVisiblePosition();
            returnTop=list.getChildCount()>0?list.getChildAt(0).getTop():0;
        }
        if(selectedBook==null || !selectedBook.id.equals(b.id))reverse=false;
        selectedBook=b;chapters.clear();show(Page.ALBUM);status(true,"");
        loadingAlbum=true;
        pendingTrack="";
        resume.setText("加载目录…");
        api.loadTracks(b,refresh,autoResume||reverse?null:first->{
            chapters.addAll(first);
            adapter.notifyDataSetChanged();
        },new Api275.Callback<List<Track>>(){
            public void onSuccess(List<Track> result){
                int visible=list.getFirstVisiblePosition();
                int top=list.getChildCount()>0?list.getChildAt(0).getTop():0;
                String anchor=visible>0&&visible<chapters.size()?chapters.get(realIndex(visible)).sourceUri:"";
                loadingAlbum=false;
                chapters.clear();
                chapters.addAll(result);selectedBook=b.withCount(result.size());
                metrics.opened(selectedBook,result);albumHeaderRefresh();
                int i=shelfIndex(b);
                if(i>=0){
                    shelf.set(i,selectedBook);persistShelf();
                    prefs.edit().putInt("seen_"+b.id,result.size()).apply();
                }
                order.setText("共 "+result.size()+" 集   ▾");
                Listening.Entry e=mark(b);int saved=e.resolve(result);
                resume.setText(active(b)||e.time>0||e.position>0||e.index>0?"继续听":"开始听");
                adapter.notifyDataSetChanged();status(false,"");
                if(!pendingTrack.isEmpty()){
                    int requested=chapterIndex(pendingTrack);
                    pendingTrack="";
                    if(requested<0){status(false,"原章节已变动，请重新选集");return;}
                    list.setSelection(realIndex(requested));
                    startAlbumAt(requested);
                    return;
                }
                if(saved<0){status(false,"原章节已变动，请重新选集");return;}
                int position=chapterIndex(anchor);
                if(position>=0)list.setSelectionFromTop(realIndex(position),top);
                else locate();
                if(autoResume)startAlbumAt(saved);
            }
            public void onError(String error){
                loadingAlbum=false;
                chapters.clear();adapter.notifyDataSetChanged();
                resume.setText("刷新目录");
                resume.setOnClickListener(v->loadAlbum(b,autoResume,true));
                status(false,"目录加载失败，"+error);
            }
        });
    }
    private int chapterIndex(String uri){
        if(!uri.isEmpty())for(int i=0;i<chapters.size();i++){
            if(uri.equals(chapters.get(i).sourceUri))return i;
        }
        return -1;
    }
    private List<Book> books(){
        switch(page){
            case BROWSE:return topicBooks;
            case TOPICS:return java.util.Collections.emptyList();
            case SHELF:return shelf;
            case DASH:case HISTORY:return history;
            case LATER:return later;
            case HOME:return feed;
            case SEARCH:return searchResults;
            default:return home;
        }
    }
    private void tap(int i){
        switch(page){
            case ALBUM:startAlbumAt(realIndex(i));return;
            case LOCAL:startLocalAt(i);return;
            case SHELF:return;
            default:break;
        }
        if(i<0||i>=books().size())return;
        Book b=books().get(i);
        if(b.id.startsWith("local:"))continueBook(b);else loadAlbum(b,false);
    }
    private boolean longPress(int i){
        if(page==Page.HISTORY && i<history.size()){confirmForget(history.get(i));return true;}
        if(page==Page.LATER&&i<later.size()){star(later.get(i));show(Page.LATER);return true;}
        if(page!=Page.LOCAL || i>=localTracks.size())return false;
        Track t=localTracks.get(i);
        AudioDownloads.Item item=downloads.get(t.sourceUri);
        if(item!=null){
            confirmDelete(java.util.Collections.singletonList(item));
            return true;
        }
        new AlertDialog.Builder(this).setTitle("从列表移除？").setMessage(t.title+"\n不会删除手机原文件。")
            .setPositiveButton("移除",(dialog,w)->{
                if(playback!=null)playback.removeLocal(java.util.Collections.singleton(t.sourceUri));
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
        if(loadingAlbum){
            pendingTrack=chapters.get(i).sourceUri;
            resume.setText("加载后播放…");
            return;
        }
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
        if(Listening.KEY.equals(key)&&(page==Page.HISTORY||page==Page.DASH)){readHistory();if(page==Page.HISTORY)historyHint();}
        if(Listening.KEY.equals(key)||key.startsWith("time_"))adapter.notifyDataSetChanged();
    };
    private void hideKeyboard(){
        ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(searchInput.getWindowToken(),0);
        root.requestFocus();
    }
    private void message(String text){Toast.makeText(this,text,Toast.LENGTH_SHORT).show();}
    @Override protected void onStart(){
        downloadPrefs.registerOnSharedPreferenceChangeListener(downloadListener);
        refreshDownloads();
        for(AudioDownloads.Item item:AudioDownloads.items(downloadPrefs)){
            if(AudioDownloads.WAITING.equals(item.state)){
                AudioDownloads.schedule(this);
                break;
            }
        }
        super.onStart();started=true;queuePage();queueCoverWindow();prefs.registerOnSharedPreferenceChangeListener(listener);
        if(page==Page.HISTORY){readHistory();historyHint();}
        adapter.notifyDataSetChanged();handler.post(ticker);
    }
    @Override protected void onStop(){
        downloadPrefs.unregisterOnSharedPreferenceChangeListener(downloadListener);
        resetCoverWindow();
        started=false;list.removeCallbacks(resumeStories);list.removeCallbacks(loadNearEnd);pageQueued=false;list.resetThumb();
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
        fileTasks.shutdown();
        if(bound)unbindService(connection);
        bound=false;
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
            if (downloads.containsKey(t.sourceUri)) continue;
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
        if (requestCode == PICK_FOLDER) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) acceptFolder(data.getData());
            return;
        }
        if (requestCode != PICK_AUDIO || resultCode != Activity.RESULT_OK || data == null) return;
        int before = localTracks.size();
        int flags = data.getFlags();
        ClipData clip = data.getClipData();
        if (clip != null) {
            for (int i = 0; i < clip.getItemCount(); i++) addAudio(clip.getItemAt(i).getUri(), flags);
        } else if (data.getData() != null) addAudio(data.getData(), flags);
        saveLocalFiles();
        show(Page.LOCAL);
        message("已导入 " + (localTracks.size()-before) + " 个本地音频文件");
    }

    private void populate(){
        resetFeed();feed.clear();
        List<Book> initial=channel==4?new ArrayList<>():new ArrayList<>(home);
        if(channel==0||channel==3)initial.addAll(Listening.read(prefs,"popular"));
        addCandidates(initial);
        feed.addAll(reserve);
        reserve.clear();
        if(channel==4 && selection!=null){
            useSelection();
            int n=Math.min(20,reserve.size());
            feed.addAll(reserve.subList(0,n));
            reserve.subList(0,n).clear();
        }
    }
    private String genre(Book b){return Discovery.genre(b);}
    private void homeHeader(){
        spotlight.removeAllViews();
        if(!feed.isEmpty()&&prefs.getBoolean("banner",true)&&getResources().getConfiguration().screenHeightDp>480){
            FrameLayout panel=new FrameLayout(this);
            panel.setBackground(rounded(0xfff3dfbd,8));panel.setClipToOutline(true);
            panel.addView(new View(this){
                protected void onDraw(Canvas c){
                    float w=getWidth(),h=getHeight();
                    Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
                    p.setShader(new LinearGradient(0,0,w,h,new int[]{0xffefd4ad,0xfffff2d7,0xffac7145},null,Shader.TileMode.CLAMP));
                    c.drawRect(0,0,w,h,p);p.setShader(null);
                    c.translate(w-h*.78f,h*.59f);c.rotate(17);c.scale(h/100,h/100);
                    p.setColor(0x462c160a);c.drawOval(-48,29,54,38,p);
                    p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(10);p.setColor(0xff744327);
                    c.drawArc(-36,-44,36,31,164,212,false,p);
                    p.setStrokeWidth(5);p.setColor(0xfff7d9a6);c.drawArc(-36,-47,36,28,168,204,false,p);
                    p.setStyle(Paint.Style.FILL);
                    for(int x:new int[]{-32,32}){
                        p.setColor(0xff61361e);c.drawRoundRect(x-13,-10,x+13,29,10,10,p);
                        p.setColor(0xffe6ba85);c.drawRoundRect(x-10,-12,x+10,24,9,9,p);
                        p.setColor(0xffbf8958);c.drawOval(x-7,-6,x+7,17,p);
                    }
                }
            },-1,-1);
            LinearLayout text=col();text.setPadding(dp(16),0,dp(114),0);
            TextView pick=label("",17,0xff512d1c,true);
            text.addView(label("每一刻聆听  都是成长",13,0xff72482a,false),size(-1,23));
            text.addView(pick,size(-1,30));
            panel.addView(text,-1,-1);spotlight.addView(panel,gap(size(-1,92),12,0,12,0));
            Runnable rotate=new Runnable(){public void run(){
                if(isDestroyed()||page!=Page.HOME||panel.getParent()!=spotlight||feed.isEmpty())return;
                Book b=feed.get(Math.floorMod(feature++,feed.size()));
                pick.setText(b.shortTitle());panel.setOnClickListener(v->loadAlbum(b,false));handler.postDelayed(this,6000);
            }};rotate.run();
            panel.setOnLongClickListener(v->{refreshHome(true);return true;});
        }
        LinearLayout tabs=row();
        for(int i=0;i<channels.length;i++){
            int k=i;tabs.addView(underlineTab(channels[i],channel==i,14,()->{channel=k;show(Page.HOME);}),fill(42));
        }
        spotlight.addView(tabs,gap(size(-1,42),10,0,10,0));
    }
    private View shelfRow(int pos){
        LinearLayout r=row();int n=cols();
        for(int i=0;i<n;i++){
            int index=pos*n+i;
            FrameLayout square=new FrameLayout(this){
                protected void onMeasure(int w,int h){super.onMeasure(w,w);}
            };
            r.addView(square,gap(fill(-2),5,5,5,5));
            if(index>=shelf.size())continue;
            Book b=shelf.get(index);
            square.addView(art(b,12,16),-1,-1);
            square.setContentDescription(b.title);
            if(b.count>0){
                TextView count=label(String.format(Locale.US,"%,d",b.count),14,WHITE,false);
                count.setBackground(rounded(0x99000000,14));count.setPadding(dp(7),0,dp(7),0);
                FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-2,dp(22),Gravity.TOP|Gravity.END);
                lp.setMargins(0,dp(8),dp(8),0);square.addView(count,lp);
            }
            square.setOnClickListener(v->loadAlbum(b,false));
            square.setOnLongClickListener(v->{subscribe(b);return true;});
        }
        return r;
    }
    private void share(String text){
        if(text.isEmpty()){message("暂无内容");return;}
        startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,text),"分享"));
    }
    private String namesOf(List<Book> books){
        StringBuilder s=new StringBuilder();for(Book b:books)s.append(b.title).append("\n");return s.toString();
    }
    private void findShelf(){
        EditText input=new EditText(this);input.setHint("书名、播音或作者");
        new AlertDialog.Builder(this).setTitle("搜索订阅").setView(input).setPositiveButton("搜索",(d,i)->{
            ArrayList<Book> hits=new ArrayList<>(shelf);
            hits.removeIf(b->!(b.title+b.teller+b.author+prefs.getString("tag"+b.id,"")).contains(input.getText().toString().trim()));
            if(hits.isEmpty()){message("未找到订阅");return;}
            new AlertDialog.Builder(this).setItems(namesOf(hits).split("\n"),(a,k)->loadAlbum(hits.get(k),false)).show();
        }).show();
    }
    private void columns(){
        new AlertDialog.Builder(this).setTitle("订阅封面列数").setSingleChoiceItems(new String[]{"两列","三列","四列"},cols()-2,(d,i)->{
            prefs.edit().putInt("cols",i+2).apply();adapter.notifyDataSetChanged();d.dismiss();
        }).show();
    }
    private void star(Book b){
        List<Book> q=new ArrayList<>(Listening.read(prefs,"later"));
        boolean remove=q.removeIf(x->x.id.equals(b.id));if(!remove)q.add(0,b);
        prefs.edit().putString("later",Listening.encode(q)).apply();message(remove?"已移出稍后再听":"已加入稍后再听");
    }
    private void about(){new AlertDialog.Builder(this).setTitle("听书盒子 v"+BuildConfig.VERSION_NAME).setMessage("长按横幅刷新推荐，长按订阅封面取消订阅。专辑页点星标加入稍后再听。").setPositiveButton("知道了",null).show();}
    private void moreMenu(){
        LinearLayout menu=col();menu.setBackground(rounded(PALE,6));menu.setPadding(0,dp(6),0,dp(6));
        PopupWindow pop=new PopupWindow(menu,Math.min(dp(248),root.getWidth()),-2,true);
        pop.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));pop.setElevation(dp(7));pop.setOutsideTouchable(true);
        String[] labels={"我的","稍后再听","播放历史","定制导航","设置"};
        int[] symbols={Glyph.USER,Glyph.QUEUE,Glyph.HISTORY,Glyph.EDIT,Glyph.GEAR};
        Runnable[] clicks={()->show(Page.DASH),()->show(Page.LATER),()->show(Page.HISTORY),this::customNav,()->settings(false)};
        for(int n=0;n<labels.length;n++){
            int k=n;LinearLayout r=row();r.addView(icon(symbols[n],labels[n],null),size(70,46));
            r.addView(label(labels[n],16,INK,false),fill(48));r.setOnClickListener(v->{pop.dismiss();clicks[k].run();});menu.addView(r,size(-1,48));
        }
        int[] xy=new int[2];nav.getLocationInWindow(xy);menu.measure(0,0);
        pop.showAtLocation(root,Gravity.TOP|Gravity.END,0,Math.max(0,xy[1]-menu.getMeasuredHeight()));
    }
    private void customNav(){
        boolean[] enabled={true,true,true};
        for(int i=0;i<3;i++)enabled[i]=prefs.getBoolean("nav"+i,true);
        new AlertDialog.Builder(this).setTitle("定制导航").setMultiChoiceItems(new String[]{"订阅","主页","下载"},enabled,(d,i,on)->{
            prefs.edit().putBoolean("nav"+i,on).apply();nav.getChildAt(i+1).setVisibility(on?View.VISIBLE:View.GONE);
        }).setPositiveButton("完成",null).show();
    }
    private TextView setting(LinearLayout box,int symbol,String name,String detail,Runnable click,String key,boolean initial){
        LinearLayout r=row();r.addView(icon(symbol,name,null),size(56,46));
        LinearLayout pair=col();pair.addView(label(name,16,INK,false),size(-1,25));
        TextView desc=label(detail,13,SUB,false);
        if(!detail.isEmpty()){desc.setMaxLines(2);pair.addView(desc,size(-1,-2));}
        r.addView(pair,gap(fill(-2),14,0,12,0));
        if(key!=null){
            Switch sw=new Switch(this);sw.setChecked(prefs.getBoolean(key,initial));
            sw.setOnCheckedChangeListener((v,on)->{prefs.edit().putBoolean(key,on).apply();if(click!=null)click.run();});
            r.addView(sw,gap(size(-2,48),0,0,14,0));r.setOnClickListener(v->sw.toggle());
        }else r.setOnClickListener(v->click.run());
        r.setTag(name+detail);box.addView(r,size(-1,76));
        return desc;
    }
    private void settings(boolean album){
        Dialog d=new Dialog(this,android.R.style.Theme_Material_Light_NoActionBar);
        LinearLayout screen=col();screen.setBackgroundColor(BG);
        LinearLayout top=row();top.addView(icon(Glyph.BACK,"返回",d::dismiss),size(56,54));
        LinearLayout title=col();title.addView(label(album?"播客设置":"设置",22,INK,false),size(-1,32));
        if(album)title.addView(label(selectedBook.title,15,INK,false),size(-1,22));
        top.addView(title,fill(62));screen.addView(top,size(-1,62));
        LinearLayout box=col();ScrollView sc=new ScrollView(this);sc.addView(box);
        if(!album){
            EditText input=new EditText(this);input.setHint("搜索…");input.setSingleLine();input.setTextSize(16);
            input.setPadding(dp(20),0,dp(12),0);input.setBackground(rounded(WHITE,28));input.setElevation(dp(2));
            input.addTextChangedListener(new TextWatcher(){
                public void beforeTextChanged(CharSequence s,int a,int b,int c){}
                public void afterTextChanged(Editable s){}
                public void onTextChanged(CharSequence s,int a,int b,int c){
                    for(int i=0;i<box.getChildCount();i++){View r=box.getChildAt(i);r.setVisibility(r.getTag().toString().contains(s)?View.VISIBLE:View.GONE);}
                }
            });
            screen.addView(input,gap(size(-1,48),8,8,8,8));
            setting(box,Glyph.HOME,"用户界面","推荐横幅、订阅封面、导航",()->new AlertDialog.Builder(this).setItems(new String[]{prefs.getBoolean("banner",true)?"隐藏横幅":"显示横幅","订阅封面列数","定制导航"},(a,i)->{
                if(i==1)columns();else if(i==2)customNav();else{prefs.edit().putBoolean("banner",!prefs.getBoolean("banner",true)).apply();if(page==Page.HOME)homeHeader();}
            }).show(),null,false);
            setting(box,Glyph.PLAY,"播放","默认播放速度",()->chooseSpeed(""),null,false);
            setting(box,Glyph.DOWNLOAD,"下载","允许使用移动数据下载",null,"mobile",true);
            directoryLabel=setting(box,Glyph.DOWNLOAD,"默认下载路径",directoryText(),this::directoryOptions,null,false);
            setting(box,Glyph.SHARE,"导出订阅","分享订阅书单",()->share(namesOf(shelf)),null,false);
            setting(box,Glyph.INFO,"通知","播放通知权限",()->startActivity(new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,getPackageName())),null,false);
            setting(box,Glyph.TRASH,"缓存管理","清除分类缓存，保留订阅和历史",()->new AlertDialog.Builder(this).setTitle("清除分类缓存？").setPositiveButton("清除",(a,i)->{topicPrefs.edit().clear().apply();clearStories();api.clearSearchCache();message("已清除分类缓存");}).setNegativeButton("取消",null).show(),null,false);
            setting(box,Glyph.INFO,"关于","听书盒子  "+BuildConfig.VERSION_NAME,this::about,null,false);
        }else{
            String id=selectedBook.id;
            setting(box,Glyph.REFRESH,"保持更新","刷新所有播客时包括此播客",null,"syncBook"+id,true);
            setting(box,Glyph.EDIT,"标签","为这本书添加个人标签",()->{
                EditText tag=new EditText(this);tag.setText(prefs.getString("tag"+id,""));
                new AlertDialog.Builder(this).setTitle("标签").setView(tag).setPositiveButton("保存",(a,i)->prefs.edit().putString("tag"+id,tag.getText().toString().trim()).apply()).show();
            },null,false);
            setting(box,Glyph.PLAY,"播放速度","开始播放此播客中剧集时使用的速度",()->chooseSpeed(id),null,false);
            setting(box,Glyph.NEXT,"自动跳过","设置每集片头秒数",()->{
                String[] seconds={"0","10","15","30","60","90"};
                new AlertDialog.Builder(this).setTitle("片头秒数").setItems(seconds,(a,i)->prefs.edit().putInt("skip"+id,Integer.parseInt(seconds[i])).apply()).show();
            },null,false);
            setting(box,Glyph.QUEUE,"每集播放完后","开启后自动播放下一集",()->{if(active(selectedBook))playback.configure();},"next"+id,true);
            setting(box,Glyph.INFO,"音量调节","设置此播客的相对音量",()->new AlertDialog.Builder(this).setItems(new String[]{"25%","50%","75%","100%"},(a,i)->{prefs.edit().putFloat("vol"+id,(i+1)*.25f).apply();if(active(selectedBook))playback.configure();}).show(),null,false);
            setting(box,Glyph.STAR,"稍后再听","加入或移出播放清单",()->star(selectedBook),null,false);
        }
        screen.addView(sc,new LinearLayout.LayoutParams(-1,0,1));d.setContentView(screen);
        if(Build.VERSION.SDK_INT>=35)screen.setOnApplyWindowInsetsListener((v,ins)->{
            android.graphics.Insets i=ins.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.ime());v.setPadding(i.left,i.top,i.right,i.bottom);return ins;
        });
        d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);d.show();
    }
    private void chooseSpeed(String id){
        new AlertDialog.Builder(this).setTitle("播放速度").setItems(new String[]{"1.0×","1.25×","1.5×","1.75×","2.0×","恢复默认"},(d,i)->{
            if(i==5)prefs.edit().remove("speed"+id).apply();else prefs.edit().putFloat("speed"+id,1f+i*.25f).apply();
            if(playback!=null&&(id.isEmpty()||active(selectedBook)))playback.configure();
        }).show();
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
        final TextView main,byline,meta,side,teaser;
        final Glyph down;
        final ProgressBar progress;
        Cell(boolean track){
            super(MainActivity.this);
            setOrientation(VERTICAL);
            setPadding(0,0,0,dp(track?0:6));
            int m=dp(track?8:6);card.setPadding(dp(track?16:6),m,dp(track?16:6),m);addView(card,size(-1,-2));
            cover=art(null,track?7:9,track?10:13);card.addView(cover,track?size(55,55):size(54,72));
            main=label("",track?16:15,INK,!track);main.setMaxLines(track?2:1);
            if(track){
                Glyph play=new Glyph(MainActivity.this,Glyph.PLAY,INK,"播放");play.setBackground(rounded(0xabffffff,16));
                cover.addView(play,new FrameLayout.LayoutParams(dp(28),dp(28),Gravity.CENTER));
            }
            byline=label("",12,SUB,false);meta=label("",track?13:11,GREEN,false);
            text.addView(main,size(-1,-2));text.addView(byline,gap(size(-1,21),0,3,0,0));
            text.addView(meta,size(-1,19));
            teaser=label("",11,SUB,false);teaser.setVisibility(GONE);text.addView(teaser,size(-1,17));
            progress=new ProgressBar(MainActivity.this,null,android.R.attr.progressBarStyleHorizontal);
            progress.setMax(1000);text.addView(progress,gap(size(-1,5),0,3,0,0));
            card.addView(text,gap(fill(-2),8,0,0,0));
            side=action("续听",GREEN,MINT,()->{});side.setFocusable(false);
            side.setPadding(0,0,0,0);card.addView(side,gap(size(52,38),6,0,0,0));
            down=icon(Glyph.DOWNLOAD,"下载本集",null);GradientDrawable rim=rounded(0,20);rim.setStroke(dp(1),INK);down.setBackground(rim);down.setVisibility(GONE);
            card.addView(down,gap(size(36,36),6,0,0,0));
        }
        void progress(long pos,long duration){
            boolean show=pos>0 && duration>0;
            progress.setVisibility(show?VISIBLE:GONE);
            if(show)progress.setProgress((int)Math.min(1000,1000*pos/duration));
        }
        void book(Book b,int index){
            card.setBackground(rounded(PALE,14));covers.bind(cover,b);
            boolean local=b.id.startsWith("local:"), subscribed=page==Page.SHELF, recent=page==Page.HISTORY||page==Page.DASH;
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
            }else{
                int state=metrics.get(b).state(b);
                String prefix=genre(b)+"    ",badge=BookStats.BADGE[state];
                SpannableString tags=new SpannableString(prefix+badge+"    "+amount);
                tags.setSpan(new android.text.style.ForegroundColorSpan(state==1?WARM:GREEN),prefix.length(),prefix.length()+badge.length(),0);
                meta.setTextColor(SUB);meta.setText(tags);
                String tail=b.title.substring(Math.min(b.title.length(),b.shortTitle().length())).replaceFirst("^[丨｜| ]+","");
                String summary=b.intro.isEmpty()?tail:b.intro;
                if(summary.isEmpty())summary=metrics.get(b).end;
                teaser.setText(summary);teaser.setVisibility(summary.isEmpty()?GONE:VISIBLE);
            }
            if(recent)teaser.setVisibility(GONE);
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
            down.setVisibility(local?GONE:VISIBLE);down.setOnClickListener(v->download(t));down.setFocusable(false);
            card.setBackground(rounded(current?MINT:BG,0));main.setText(t.title);main.setTextColor(current?GREEN:INK);
            side.setVisibility(local && downloads.containsKey(t.sourceUri)?VISIBLE:GONE);
            if(local){
                side.setText("删除");
                side.setOnClickListener(v->{
                    AudioDownloads.Item item=downloads.get(t.sourceUri);
                    if(item!=null)confirmDelete(java.util.Collections.singletonList(item));
                });
            }
            byline.setVisibility(GONE);
            String info=current?(playback.player().isPlaying()?"正在播放":"当前章节"):saved?"上次听到":local?"本地音频":"第 "+t.number+" 条";
            if(pos>0)info+="   ·   "+asTime(pos);
            if(length>0)info+=(pos>0?" / ":"   ·   ")+asTime(length);
            if(local){
                AudioDownloads.Item item=downloads.get(t.sourceUri);
                info=item==null?"手机导入":"已下载 · "+fileSize(item.bytes);
                if(current)info+=" · 正在收听";
                else if(pos>0)info+=" · "+asTime(pos);
            }
            meta.setText(info);meta.setTextColor(current||saved?GREEN:SUB);progress(pos,length);
        }
    }
    private final class RowAdapter extends BaseAdapter{
        public int getCount(){
            if(page==Page.BROWSE)return topicBooks.size();
            if(page==Page.ALBUM)return chapters.size();
            if(page==Page.LOCAL)return localTracks.size();
            if(page==Page.SHELF)return (shelf.size()+cols()-1)/cols();
            return books().size();
        }
        public int getViewTypeCount(){return 4;}
        public int getItemViewType(int pos){
            if(page==Page.SHELF)return 2;
            if(page==Page.BROWSE)return 3;
            return page==Page.LOCAL||page==Page.ALBUM?1:0;
        }
        public Object getItem(int pos){
            if(page==Page.ALBUM)return chapters.get(realIndex(pos));
            if(page==Page.LOCAL)return localTracks.get(pos);
            int index=page==Page.SHELF?pos*cols():pos;
            return index<0||index>=books().size()?null:books().get(index);
        }
        public long getItemId(int pos){return pos;}
        public View getView(int pos,View convert,ViewGroup parent){
            int type=getItemViewType(pos);
            if(type==2)return shelfRow(pos);
            if(type==3){
                BrowseCell cell=convert instanceof BrowseCell?(BrowseCell)convert:new BrowseCell();
                cell.bind(topicBooks.get(pos));return cell;
            }

            Cell cell=convert instanceof Cell?(Cell)convert:new Cell(type==1);
            if(type==1)cell.track((Track)getItem(pos),page==Page.LOCAL?pos:realIndex(pos));
            else cell.book((Book)getItem(pos),pos);
            return cell;
        }
    }
}
