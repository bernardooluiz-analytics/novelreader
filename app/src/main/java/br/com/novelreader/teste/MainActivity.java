package br.com.novelreader.teste;

import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.net.Uri;
import android.text.InputType;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import com.google.mlkit.nl.translate.*;
import com.google.mlkit.common.model.DownloadConditions;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.*;

/** The original site is loaded normally. Only visible story text is copied into the reader. */
public final class MainActivity extends Activity implements SpeechService.Listener {
    private static final String INITIAL="https://www.empirenovel.com/novel/strongest-hammer-god/184";
    private static final int PAPER=0xfff8f5ee, INK=0xff282622, SECOND=0xff777168, LINE=0xffe5ded2, ACCENT=0xff526b50;
    private WebView browser;
    private FrameLayout content;
    private ScrollView scroll;
    private TextView body, title, state, language;
    private Glyph playButton, previousButton, nextButton, modeButton;
    private final Handler main=new Handler(Looper.getMainLooper());
    private Translator translator;
    private String extractor="", currentUrl=INITIAL, requestedUrl=INITIAL, chapterTitle="", original="", translated="", next="", prev="", translatedFor="";
    private int generation=0,layoutTicket=0;
    private static final Reading.Place TOP=new Reading.Place(0,0);
    private Reading.Place anchor=TOP,audioPlace;
    /** Where the last render left the page. While it has not moved, the exact place is kept instead of measured again. */
    private int placedAt=-1;
    private String shown="",anchorKey="";
    private String englishHeading="",portugueseHeading="",chapterNumber="";
    private String heading(){
        if(englishHeading.isEmpty())return "Texto colado";
        if(!preferPt)return englishHeading;
        return Heading.format(portugueseHeading.isEmpty()?englishHeading:portugueseHeading,chapterNumber,true);
    }
    private String pageText(){
        String text=visibleText();
        if(text.isEmpty()||englishHeading.isEmpty())return text;
        return heading()+"\n\n"+text;
    }
    private boolean positioning=false;
    private final LinkedHashMap<String,String> recentTranslations=new LinkedHashMap<>();
    private String visibleText(){return Reading.visible(preferPt,original,translated);}
    private void saveReading(){
        if(!readerMode||positioning||shown.isEmpty()||body.getLayout()==null)return;
        android.text.Layout layout=body.getLayout();
        if(scroll.getScrollY()!=placedAt){
            int line=layout.getLineForVertical(Math.max(0,scroll.getScrollY()-body.getTotalPaddingTop()));
            anchor=scroll.getScrollY()<=0?TOP:Reading.Place.of(shown,Math.max(0,layout.getLineStart(line)));
            placedAt=scroll.getScrollY();
        }
        if(!anchorKey.isEmpty())getPreferences(MODE_PRIVATE).edit().putInt(anchorKey,Math.max(0,anchor.paragraph-1)).apply();
    }
    private void resetReading(){
        cancelGemini();byGemini=false;lastIssue="";englishHeading="";portugueseHeading="";chapterNumber="";requestedStart=carry?0:-1;followNow();
        SpeechService.cancelPending();
        saveReading();layoutTicket++;positioning=false;anchorKey="";shown="";anchor=TOP;audioPlace=null;placedAt=-1;
    }
    private void restoreReading(){
        anchorKey="paragraph:"+currentUrl;
        int paragraph=getPreferences(MODE_PRIVATE).getInt(anchorKey,0);
        anchor=paragraph>0?new Reading.Place(paragraph+1,0):TOP;
        String hit=enabled()?null:recentTranslations.get(original);
        if(hit!=null){translated=hit;translatedFor=original;}
    }
    private void chapterPicker(){
        Matcher number=Pattern.compile("^(https://[^?#]*?/)([0-9]+)(/?)([?#].*)?$").matcher(currentUrl);
        if(!number.matches()||"Texto colado".equals(chapterTitle)){addressDialog();return;}
        EditText input=new EditText(this);input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setText(number.group(2));input.setSelectAllOnFocus(true);
        LinearLayout frame=row();frame.setPadding(dp(22),0,dp(22),0);frame.addView(input,new LinearLayout.LayoutParams(-1,-2));
        new AlertDialog.Builder(this).setTitle("Ir para o capítulo").setView(frame)
            .setNeutralButton("Outra novel",(dialog,which)->addressDialog()).setNegativeButton("Cancelar",null)
            .setPositiveButton("Ir",(dialog,which)->{
                String target=input.getText().toString().trim();
                if(!target.matches("[0-9]{1,8}")){toast("Número inválido");return;}
                load(number.group(1)+target+number.group(3)+(number.group(4)==null?"":number.group(4)),false);
            }).show();
    }
    private boolean readerMode=false, preferPt=true, translating=false, carry=false, queuedPlay=false, destroyed=false, failedPage=false, foreground=false, restoringPlayback=false;
    private boolean dark=false;
    private float readingSize=19f;
    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);
        var preferences=getPreferences(MODE_PRIVATE);
        currentUrl=preferences.getString("last_url",INITIAL);
        preferPt=preferences.getBoolean("prefer_pt",true);
        readingSize=preferences.getFloat("font",19f);
        dark=preferences.getBoolean("dark",false);
        extractor=asset("extract.js");ads=new AdBlock(asset("ads.txt"));
        buildUi();
        SpeechService.attach(this);
        SpeechService playing=SpeechService.active();
        boolean restore=playing!=null&&secureUrl(playing.currentUrl());
        if(restore&&!playing.isWaiting())preferPt=playing.inPortuguese();
        loadInternal(restore?playing.currentUrl():currentUrl,false,restore);
        main.postDelayed(()->checkUpdate(false),2500);
    }
    private String asset(String name){
        try(InputStream in=getAssets().open(name);ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buffer=new byte[4096];int n;while((n=in.read(buffer))!=-1)out.write(buffer,0,n);
            return new String(out.toByteArray(),StandardCharsets.UTF_8);
        }catch(IOException e){toast("Arquivo interno indisponível: "+name);return "";}
    }
    private int dp(float x){return (int)(x*getResources().getDisplayMetrics().density+.5f);}
    private LinearLayout row(){LinearLayout r=new LinearLayout(this);r.setOrientation(LinearLayout.HORIZONTAL);r.setGravity(Gravity.CENTER_VERTICAL);return r;}
    private TextView text(String s,float size,int color){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);return t;}
    private GradientDrawable fill(int color,int corner){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(corner));return d;}
    private Glyph icon(LinearLayout r,String symbol,String description,int width,Runnable click){
        Glyph g=new Glyph(symbol,description);r.addView(g,new LinearLayout.LayoutParams(dp(width),dp(48)));g.setOnClickListener(v->click.run());return g;
    }
    private void line(LinearLayout root){View v=new View(this);v.setBackgroundColor(LINE);root.addView(v,new LinearLayout.LayoutParams(-1,dp(1)));}
    private void buildUi(){
        FrameLayout root=new FrameLayout(this);root.setBackgroundColor(PAPER);
        getWindow().setStatusBarColor(Color.TRANSPARENT);getWindow().setNavigationBarColor(Color.TRANSPARENT);
        if(Build.VERSION.SDK_INT>=28){
            WindowManager.LayoutParams window=getWindow().getAttributes();
            window.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(window);
        }
        if(Build.VERSION.SDK_INT>=29)getWindow().setNavigationBarContrastEnforced(false);
        getWindow().getDecorView().setSystemUiVisibility(SCREEN);
        topBar=bar();bottomBar=bar();
        LinearLayout header=row();header.setPadding(dp(4),0,dp(4),0);
        icon(header,"back","Voltar no navegador",44,()->{if(readerMode)leaveReader();else if(browser.canGoBack())browser.goBack();});
        LinearLayout labels=new LinearLayout(this);labels.setOrientation(LinearLayout.VERTICAL);labels.setGravity(Gravity.CENTER_VERTICAL);
        title=text("Novel Reader",15,INK);title.setSingleLine(true);title.setEllipsize(android.text.TextUtils.TruncateAt.END);title.setTypeface(null,Typeface.BOLD);
        state=text("",11,SECOND);state.setSingleLine(true);state.setEllipsize(android.text.TextUtils.TruncateAt.END);
        labels.addView(title);labels.addView(state);labels.setOnClickListener(v->chapterPicker());
        labels.setContentDescription("Toque para escolher o capítulo ou outra novel");
        header.addView(labels,new LinearLayout.LayoutParams(0,dp(48),1));
        language=text("PT",13,ACCENT);language.setGravity(Gravity.CENTER);language.setTypeface(null,Typeface.BOLD);
        language.setContentDescription("Alternar Português e inglês");header.addView(language,new LinearLayout.LayoutParams(dp(42),dp(48)));
        language.setOnClickListener(v->changeLanguage());
        modeButton=icon(header,"book","Alternar página e modo leitura",44,this::toggleMode);
        icon(header,"more","Opções do leitor",42,this::menu);
        topBar.addView(header,new LinearLayout.LayoutParams(-1,dp(49)));line(topBar);
        content=new FrameLayout(this);root.addView(content,new FrameLayout.LayoutParams(-1,-1));
        createBrowser();
        buildReader(root);
    }
    private static final int SCREEN=View.SYSTEM_UI_FLAG_LAYOUT_STABLE|View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        |View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
    private static final int HIDDEN=View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;
    /** The bars float over the page, so hiding them never moves the text. */
    private LinearLayout topBar,bottomBar;
    private int topSpace,bottomSpace,keyboard;
    private boolean immersed;
    private long revealedAt;
    private LinearLayout bar(){
        LinearLayout b=new LinearLayout(this);b.setOrientation(LinearLayout.VERTICAL);b.setBackgroundColor(PAPER);b.setClickable(true);return b;
    }
    private WindowInsets fitScreen(View root,WindowInsets insets){
        int left=insets.getStableInsetLeft(),right=insets.getStableInsetRight(),above=insets.getStableInsetTop(),below=insets.getStableInsetBottom();
        if(Build.VERSION.SDK_INT>=28&&insets.getDisplayCutout()!=null){
            DisplayCutout cut=insets.getDisplayCutout();
            left=Math.max(left,cut.getSafeInsetLeft());right=Math.max(right,cut.getSafeInsetRight());
            above=Math.max(above,cut.getSafeInsetTop());below=Math.max(below,cut.getSafeInsetBottom());
        }
        root.setPadding(left,0,right,0);
        topBar.setPadding(0,above,0,0);bottomBar.setPadding(0,0,0,below);
        topSpace=above+dp(49)+dp(1);bottomSpace=below+dp(1)+dp(6)+dp(56);
        keyboard=insets.getSystemWindowInsetBottom()>below?insets.getSystemWindowInsetBottom():0;
        scroll.setPadding(dp(22),topSpace+dp(16),dp(22),bottomSpace+dp(28));
        placeBrowser();
        return Build.VERSION.SDK_INT>=30?WindowInsets.CONSUMED:insets.consumeSystemWindowInsets();
    }
    /** The original page is not a reading page: it stays between the bars and above the keyboard. */
    private void placeBrowser(){
        FrameLayout.LayoutParams place=new FrameLayout.LayoutParams(-1,-1);
        place.topMargin=topSpace;place.bottomMargin=Math.max(bottomSpace,keyboard);
        browser.setLayoutParams(place);
    }
    private int viewTop(){return scroll.getScrollY()+(immersed?0:topSpace);}
    private int viewHeight(){return scroll.getHeight()-(immersed?0:topSpace+bottomSpace);}
    private boolean atEnd(){
        return scroll.getScrollY()>=body.getHeight()+scroll.getPaddingTop()+scroll.getPaddingBottom()-scroll.getHeight();
    }
    /** Full screen while reading: only the text stays on the screen. */
    private void immerse(boolean hide){
        if(hide&&(!readerMode||shown.isEmpty()||positioning||atEnd()
            ||((android.view.accessibility.AccessibilityManager)getSystemService(ACCESSIBILITY_SERVICE)).isTouchExplorationEnabled()))return;
        if(immersed==hide)return;
        immersed=hide;
        if(!hide)revealedAt=SystemClock.uptimeMillis();
        getWindow().getDecorView().setSystemUiVisibility(hide?SCREEN|HIDDEN:SCREEN);
        slide(topBar,hide?-topSpace:0);slide(bottomBar,hide?bottomSpace:0);
        SharedPreferences pref=getPreferences(MODE_PRIVATE);
        if(hide&&!pref.getBoolean("full_hint",false)){
            pref.edit().putBoolean("full_hint",true).apply();
            Toast.makeText(this,"Tela cheia. Para ver os menus, role um pouco para cima ou toque na margem.",Toast.LENGTH_LONG).show();
        }
    }
    private void slide(View bar,int distance){
        bar.setVisibility(View.VISIBLE);
        bar.animate().translationY(distance).setDuration(180).withEndAction(()->{if(immersed)bar.setVisibility(View.INVISIBLE);});
    }
    /** Also used to rebuild the page when Android kills the browser process to free memory. */
    private void createBrowser(){
        browser=new WebView(this);
        browser.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT,false);
        WebSettings w=browser.getSettings();w.setJavaScriptEnabled(true);w.setDomStorageEnabled(true);w.setAllowFileAccess(false);w.setAllowContentAccess(false);w.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        CookieManager.getInstance().setAcceptCookie(true);
        browser.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){
                if(!r.isForMainFrame())return false;
                if(!"https".equalsIgnoreCase(r.getUrl().getScheme())||reading()||ads.blocks(r.getUrl().getHost()))return true;
                String from=v.getUrl();
                if(from==null||r.isRedirect()||!knownSite(from)||AdBlock.site(Uri.parse(from).getHost()).equals(AdBlock.site(r.getUrl().getHost())))return false;
                toast("Link para outro site bloqueado");return true;
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest r){
                if(r.isForMainFrame()||!ads.blocks(r.getUrl().getHost()))return null;
                return new WebResourceResponse("text/plain","utf-8",new ByteArrayInputStream(new byte[0]));
            }
            @Override public boolean onRenderProcessGone(WebView v,RenderProcessGoneDetail d){
                if(v!=browser||destroyed)return true;
                content.removeView(v);v.destroy();createBrowser();
                if(reading())stale=true;else loadInternal(requestedUrl,carry,false);
                return true;
            }
            @Override public void onPageStarted(WebView v,String address,Bitmap favicon){
                // The page tried to reload or was hijacked by an ad behind the reader. The narration goes on.
                if(reading()){stale=true;v.stopLoading();return;}
                resetReading();queuedPlay=false;generation++;failedPage=false;currentUrl=address;original="";translated="";translatedFor="";translating=false;next="";prev="";
                
                if(!carry&&!restoringPlayback&&SpeechService.active()!=null)SpeechService.active().stopReading();
                showBrowser();setState("Carregando…");title.setText(urlTitle(address));
            }
            @Override public void onPageFinished(WebView v,String address){
                if(reading()||failedPage||!Objects.equals(address,v.getUrl()))return;
                if(stay){stay=false;setState("Página original");return;}
                currentUrl=address;int token=generation;
                main.postDelayed(()->extract(token,0),500);
            }
            @Override public void onReceivedError(WebView v,WebResourceRequest r,WebResourceError e){
                if(r.isForMainFrame()&&!reading())pageFailed("Falha de conexão");
            }
            @Override public void onReceivedHttpError(WebView v,WebResourceRequest r,WebResourceResponse e){
                // 403 and 503 are left alone because sites use them for the human verification page.
                int code=e.getStatusCode();
                if(r.isForMainFrame()&&!reading()&&code>=500&&code!=503)pageFailed("O site está fora do ar ("+code+")");
            }
        });
        content.addView(browser,0);placeBrowser();
    }
    private final Runnable reload=()->{if(!destroyed&&carry&&original.isEmpty())browser.loadUrl(requestedUrl);};
    /** While listening, temporary failures are retried before giving up. */
    private void pageFailed(String message){
        failedPage=true;
        if(carry&&loadTries<4){
            loadTries++;setState("Reconectando…");
            main.removeCallbacks(reload);main.postDelayed(reload,3000L*loadTries);
            return;
        }
        showBrowser();setState(message);cancelAuto("Não foi possível carregar o capítulo.");
    }
    private AdBlock ads=new AdBlock("");
    /** stale: the page behind the reader was interrupted. stay: show the page without opening the reader. */
    private boolean stale,stay;
    private int loadTries;
    private boolean reading(){return readerMode&&!original.isEmpty();}
    private boolean knownSite(String url){
        String site=AdBlock.site(Uri.parse(url).getHost());
        for(String item:getPreferences(MODE_PRIVATE).getString("recent","").split("\n"))
            if(!item.isEmpty()&&site.equals(AdBlock.site(Uri.parse(item).getHost())))return true;
        return false;
    }
    private void leaveReader(){
        boolean reload=stale;
        showBrowser();setState("Página original");
        if(reload){stale=false;stay=true;browser.loadUrl(currentUrl);}
    }
    private void buildReader(FrameLayout root){
        scroll=new ScrollView(this){
            float origin,turn;
            @Override public boolean dispatchTouchEvent(MotionEvent e){
                int action=e.getActionMasked();
                if(action==MotionEvent.ACTION_DOWN)origin=turn=e.getY();
                if(action==MotionEvent.ACTION_MOVE&&Math.abs(origin-e.getY())>ViewConfiguration.get(getContext()).getScaledTouchSlop()){
                    following=false;centerRequested=false;
                    // Reading on hides the bars. Going back a little shows them.
                    turn=immersed?Math.min(turn,e.getY()):Math.max(turn,e.getY());
                    if(Math.abs(e.getY()-turn)>dp(32)&&!body.hasSelection()){immerse(!immersed);turn=e.getY();}
                }
                return super.dispatchTouchEvent(e);
            }
            /** The selectable text asks to show its invisible cursor whenever the layout changes, which threw the page back to the start. */
            @Override public boolean requestChildRectangleOnScreen(View child,Rect area,boolean immediate){
                return body.hasSelection()&&super.requestChildRectangleOnScreen(child,area,immediate);
            }
        };scroll.setFillViewport(true);scroll.setVisibility(View.GONE);
        scroll.setClipToPadding(false);scroll.setBackgroundColor(dark?0xff1b1b1b:PAPER);
        body=text("",readingSize,dark?0xffe8e2d7:INK);body.setTypeface(Typeface.create("serif",Typeface.NORMAL));body.setTextIsSelectable(true);body.setLineSpacing(dp(4),1.10f);body.setTextSize(readingSize);
        enableJump();
        scroll.addView(body,new ScrollView.LayoutParams(-1,-2));content.addView(scroll,new FrameLayout.LayoutParams(-1,-1));
        scroll.setOnScrollChangeListener((v,x,y,oldX,oldY)->{
            if(readerMode&&!positioning&&!shown.isEmpty())showProgress();
            if(immersed&&y>oldY&&atEnd())immerse(false);
        });
        line(bottomBar);
        returnButton=new Glyph("up","Voltar à narração");
        returnButton.setVisibility(View.GONE);
        returnButton.setOnClickListener(v->{followNow();centerRequested=true;track();});
        FrameLayout.LayoutParams floating=new FrameLayout.LayoutParams(dp(50),dp(50),Gravity.END|Gravity.CENTER_VERTICAL);
        floating.rightMargin=dp(8);
        content.addView(returnButton,floating);
        meter=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        meter.setMax(1000);meter.setProgressTintList(ColorStateList.valueOf(0xff287adb));
        meter.setContentDescription("Progresso do capítulo");
        bottomBar.addView(meter,new LinearLayout.LayoutParams(-1,dp(6)));
        LinearLayout controls=row();controls.setPadding(dp(6),0,dp(6),0);controls.setBackgroundColor(PAPER);
        previousButton=icon(controls,"previous","Capítulo anterior",52,()->navigate(-1,false));
        icon(controls,"refresh","Recarregar capítulo",44,()->{if(original.isEmpty()){failedPage=false;browser.reload();}else load(currentUrl,false);});
        rateButton=text(Words.label(rate()),15,ACCENT);rateButton.setGravity(Gravity.CENTER);
        rateButton.setTypeface(Typeface.DEFAULT_BOLD);rateButton.setSingleLine(true);
        rateButton.setContentDescription("Velocidade da narração");rateButton.setOnClickListener(v->speedMenu());
        controls.addView(rateButton,new LinearLayout.LayoutParams(dp(52),dp(48)));
        View sp=new View(this);controls.addView(sp,new LinearLayout.LayoutParams(0,1,1));
        playButton=icon(controls,"play","Ouvir capítulo",64,this::playPause);
        icon(controls,"stop","Parar narração",44,()->{SpeechService.cancelPending();queuedPlay=false;carry=false;requestedStart=-1;SpeechService s=SpeechService.active();if(s!=null)s.stopReading();updateMedia();});
        controls.addView(new View(this),new LinearLayout.LayoutParams(0,1,1));
        nextButton=icon(controls,"next","Próximo capítulo",52,()->navigate(1,false));
        bottomBar.addView(controls,new LinearLayout.LayoutParams(-1,dp(56)));
        root.addView(topBar,new FrameLayout.LayoutParams(-1,-2,Gravity.TOP));
        root.addView(bottomBar,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
        root.setOnApplyWindowInsetsListener(this::fitScreen);
        setContentView(root);updateMedia();
    }
    private void setState(String s){state.setText(s);}
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
    private String urlTitle(String url){
        List<String> p=Uri.parse(url).getPathSegments();if(p.size()>=2){
            String book=p.get(p.size()-2).replace('-',' ');String number=p.get(p.size()-1);
            if(!book.isEmpty())book=Character.toUpperCase(book.charAt(0))+book.substring(1);
            return number.matches("[0-9]+")?book+" · "+number:book;
        }return Optional.ofNullable(Uri.parse(url).getHost()).orElse("Novel Reader");
    }
    private void addressDialog(){
        EditText input=new EditText(this);input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);input.setSingleLine(true);input.setText(currentUrl);input.setSelectAllOnFocus(true);
        LinearLayout frame=new LinearLayout(this);frame.setPadding(dp(20),0,dp(20),0);frame.addView(input,new LinearLayout.LayoutParams(-1,-2));
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Endereço da novel").setView(frame).setNegativeButton("Cancelar",null).setPositiveButton("→",(dialog,n)->load(input.getText().toString(),false)).create();d.show();
    }
    private void rememberNovel(){
        SharedPreferences pref=getPreferences(MODE_PRIVATE);
        String book=currentUrl.replaceFirst("/[0-9]+/?([?#].*)?$","");
        List<String> history=new ArrayList<>();history.add(currentUrl);
        for(String item:pref.getString("recent","").split("\n")){
            if(secureUrl(item)&&!book.equals(item.replaceFirst("/[0-9]+/?([?#].*)?$",""))&&history.size()<12)history.add(item);
        }
        pref.edit().putString("recent",String.join("\n",history)).apply();
    }
    private void historyDialog(){
        saveReading();
        SharedPreferences pref=getPreferences(MODE_PRIVATE);
        String recent=pref.getString("recent","");
        if(recent.isEmpty()){toast("Abra uma novel primeiro.");return;}
        String[] urls=recent.split("\n");String[] items=new String[urls.length];
        for(int i=0;i<urls.length;i++){
            items[i]=urlTitle(urls[i])+" · § "+(1+pref.getInt("paragraph:"+urls[i],0));
        }
        new AlertDialog.Builder(this).setTitle("Continuar lendo").setItems(items,(d,i)->load(urls[i],false)).show();
    }
    private ProgressBar meter;
    private Words words=new Words("");
    private TextView rateButton;
    private int requestedStart=-1;
    private int rate(){return voices().getInt("rate",Words.DEFAULT);}
    private void durationLabel(){
        if(readerMode&&!shown.isEmpty())setState((preferPt?(byGemini?"Gemini":lastIssue.isEmpty()?"Local":"Local · Gemini indisponível"):"Original")+" · ≈ "+Words.minutes(shown,rate())+" min");
    }
    private void speedMenu(){
        String[] options=new String[Words.RATES.length];
        for(int i=0;i<options.length;i++)options[i]=Words.label(Words.RATES[i]);
        new AlertDialog.Builder(this).setTitle("Velocidade da narração")
            .setSingleChoiceItems(options,Arrays.binarySearch(Words.RATES,rate()),(dialog,which)->{
                voices().edit().putInt("rate",Words.RATES[which]).apply();
                SpeechService active=SpeechService.active();
                if(active!=null)active.changeSpeed();
                rateButton.setText(Words.label(rate()));durationLabel();dialog.dismiss();
            }).show();
    }
    private int visibleStart(){
        if(positioning||body.getLayout()==null)return anchor.in(shown);
        if(scroll.getScrollY()<=0)return 0;
        android.text.Layout l=body.getLayout();
        int line=l.getLineForVertical(Math.max(0,scroll.getScrollY()-body.getTotalPaddingTop()));
        return words.first(l.getLineStart(line));
    }
    private boolean audioVisible(int offset){
        android.text.Layout l=body.getLayout();
        if(l==null||offset>shown.length())return false;
        int line=l.getLineForOffset(offset),padding=scroll.getPaddingTop()+body.getTotalPaddingTop();
        return Words.direction(padding+l.getLineTop(line),padding+l.getLineBottom(line),viewTop(),viewHeight())==0;
    }
    /** After a change of language the narration goes on from the same sentence, unless the reader moved away from it. */
    private int resumeStart(){
        if(audioPlace!=null){
            int k=sentences.at(audioPlace.in(shown));
            if(k>=0&&(positioning||audioVisible(sentences.starts[k])))return sentences.starts[k];
        }
        return visibleStart();
    }
    /** Moves at once. Asking twice also ends any scroll animation, which would drag the page back afterwards. */
    private void jumpTo(int y){
        scroll.smoothScrollTo(0,y);scroll.smoothScrollTo(0,y);
    }
    private void enableJump(){
        GestureDetector taps=new GestureDetector(this,new GestureDetector.SimpleOnGestureListener(){
            String tappedText;
            int ticket;
            boolean selected;
            @Override public boolean onDown(MotionEvent e){
                ticket=layoutTicket;tappedText=shown;selected=body.hasSelection();return true;
            }
            @Override public boolean onSingleTapConfirmed(MotionEvent e){
                if(ticket!=layoutTicket||shown!=tappedText||!readerMode||positioning||shown.isEmpty()||selected||body.hasSelection())return false;
                if(!listenFrom(e))immerse(!immersed);
                return true;
            }
            /** With the narration open, touching a word reads from it. Any other touch shows or hides the bars. */
            private boolean listenFrom(MotionEvent e){
                SpeechService s=SpeechService.active();
                if(s==null||!s.isFor(chapterTitle,currentUrl,preferPt,shown))return false;
                android.text.Layout l=body.getLayout();
                if(l==null)return false;
                int y=(int)e.getY()-body.getTotalPaddingTop()+body.getScrollY();
                float x=e.getX()-body.getTotalPaddingLeft()+body.getScrollX();
                if(y<0||y>=l.getHeight())return false;
                int line=l.getLineForVertical(y);
                if(x<l.getLineLeft(line)||x>l.getLineRight(line))return false;
                int pos=l.getOffsetForHorizontal(line,x);
                if(pos<0||pos>shown.length())return false;
                int k=words.at(pos);
                if(k<0)return false;
                int a=words.starts[k],b=words.ends[k];
                if(l.getLineForOffset(a)!=line||x<l.getPrimaryHorizontal(a)-dp(3))return false;
                if(l.getLineForOffset(b)==line&&x>l.getPrimaryHorizontal(b)+dp(3))return false;
                followNow();marked=-2;
                s.seekWord(words.starts[k]);track();return true;
            }
        });
        body.setOnTouchListener((v,event)->{
            taps.onTouchEvent(event);return false;
        });
        GestureDetector margin=new GestureDetector(this,new GestureDetector.SimpleOnGestureListener(){
            @Override public boolean onSingleTapUp(MotionEvent e){
                if(e.getX()>=scroll.getPaddingLeft()&&e.getX()<=scroll.getWidth()-scroll.getPaddingRight())return false;
                immerse(!immersed);return true;
            }
        });
        scroll.setOnTouchListener(new View.OnTouchListener(){
            boolean whole;
            @Override public boolean onTouch(View v,MotionEvent event){
                // A drag that started on the text arrives here without its beginning and is not a tap.
                if(event.getActionMasked()==MotionEvent.ACTION_DOWN)whole=true;
                if(whole)margin.onTouchEvent(event);
                if(event.getActionMasked()==MotionEvent.ACTION_UP||event.getActionMasked()==MotionEvent.ACTION_CANCEL)whole=false;
                return false;
            }
        });
    }
    private android.text.style.ForegroundColorSpan mark;
    private int marked=-1,markedSentence=-1;
    private Sentences sentences=new Sentences("",true);
    private Glyph returnButton;
    private boolean following=true,centerRequested;
    private int direction=0;
    private long scrollingUntil;
    private void followNow(){
        following=true;centerRequested=false;scrollingUntil=0;
    }
    private void showReturn(int d){
        if(direction==d)return;
        direction=d;
        returnButton.setVisibility(d==0?View.GONE:View.VISIBLE);
        if(d!=0){
            returnButton.setSymbol(d<0?"up":"down");
            returnButton.setContentDescription(d<0?"Voltar à narração acima":"Voltar à narração abaixo");
        }
    }
    private void followWord(int from,int to,boolean playing){
        android.text.Layout l=body.getLayout();
        if(l==null||scroll.getHeight()==0)return;
        int padding=scroll.getPaddingTop()+body.getTotalPaddingTop();
        int top=padding+l.getLineTop(l.getLineForOffset(from));
        int bottom=padding+l.getLineBottom(l.getLineForOffset(to-1));
        int y=viewTop(),height=viewHeight(),covered=y-scroll.getScrollY();
        int off=Words.direction(top,bottom,y,height);
        if(centerRequested){
            centerRequested=false;scrollingUntil=SystemClock.uptimeMillis()+320;
            jumpTo(Math.max(0,(top+bottom-height)/2-covered));
            showReturn(0);return;
        }
        if(!following||!playing){showReturn(off);return;}
        showReturn(0);
        if((off!=0||bottom>y+height*0.69f)&&SystemClock.uptimeMillis()>=scrollingUntil){
            scrollingUntil=SystemClock.uptimeMillis()+320;
            int target=(off<0?top-height/3:bottom-(int)(height*0.66f))-covered;
            if(target<scroll.getScrollY()||!atEnd()){
                scroll.smoothScrollTo(0,Math.max(0,target));
                if(off>=0&&SystemClock.uptimeMillis()-revealedAt>6000)immerse(true);
            }
        }
    }

    private final Runnable tick=new Runnable(){
        public void run(){
            if(!foreground||destroyed)return;
            track();
            SpeechService active=SpeechService.active();
            main.postDelayed(this,readerMode&&active!=null&&active.wantsPlayback()?50:220);
        }
    };
    /** The blue bar tells how far the page has been read, wherever the narration is. */
    private void showProgress(){
        int range=body.getHeight()+scroll.getPaddingTop()+scroll.getPaddingBottom()-scroll.getHeight();
        meter.setProgress(range<=0?1000:(int)(1000L*scroll.getScrollY()/range));
    }
    private void track(){
        if(!readerMode||shown.isEmpty()){showReturn(0);meter.setProgress(0);return;}
        if(positioning||!(body.getText() instanceof android.text.Spannable))return;
        android.text.Spannable page=(android.text.Spannable)body.getText();
        SpeechService s=SpeechService.active();
        boolean audio=s!=null&&s.isFor(chapterTitle,currentUrl,preferPt,shown);
        int pos=audio?Math.min(shown.length(),s.offset()):0;
        showProgress();
        int word=audio&&pos<shown.length()?words.at(pos):-1;
        if(word<0){showReturn(0);centerRequested=false;}
        if(word==marked){
            if(word>=0)followWord(words.starts[word],words.ends[word],s.wantsPlayback());
            return;
        }
        int sentence=word<0?-1:sentences.at(words.starts[word]);
        boolean repaint=mark==null||marked<0||sentence!=markedSentence;
        marked=word;
        if(repaint){
            if(mark!=null)page.removeSpan(mark);
            mark=null;markedSentence=sentence;
            if(sentence>=0&&sentences.ends[sentence]<=page.length()){
                mark=new android.text.style.ForegroundColorSpan(dark?0xff80c9ff:0xff005ec4);
                page.setSpan(mark,sentences.starts[sentence],sentences.ends[sentence],android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        if(word<0)return;
        int from=words.starts[word],to=words.ends[word];
        if(to>page.length())return;
        followWord(from,to,s.wantsPlayback());
    }
    private android.speech.tts.TextToSpeech sample;
    private SharedPreferences voices(){return getSharedPreferences("voice",MODE_PRIVATE);}
    private void closeSample(){
        if(sample!=null){sample.stop();sample.shutdown();sample=null;}
    }
    private void resetVoice(){
        SpeechService s=SpeechService.active();
        if(s!=null&&s.inPortuguese()&&!s.isWaiting())s.navigationFailed();
        toast("Salvo. Toque em ▶ para ouvir.");
    }
    private void namesDialog(){
        EditText edit=new EditText(this);edit.setMinLines(4);
        edit.setText(voices().getString("names",Narration.DEFAULT));
        new AlertDialog.Builder(this).setTitle("Pronúncia em português")
          .setMessage("Uma por linha. O texto continua igual. Apague tudo para desativar.")
          .setView(edit).setNegativeButton("Cancelar",null).setPositiveButton("Salvar",(d,i)->{
            String rules=edit.getText().toString();
            try{new Narration("",rules);}
            catch(IllegalArgumentException ex){toast(ex.getMessage());return;}
            voices().edit().putString("names",rules).apply();resetVoice();
          }).show();
    }
    private void chooseVoice(){
        if(sample!=null)return;
        SpeechService service=SpeechService.active();
        if(service!=null&&service.wantsPlayback())service.toggle();
        sample=new android.speech.tts.TextToSpeech(this,result->main.post(()->{
            if(destroyed||sample==null)return;
            if(result!=android.speech.tts.TextToSpeech.SUCCESS){closeSample();toast("Vozes indisponíveis.");return;}
            Set<android.speech.tts.Voice> all=sample.getVoices();
            List<android.speech.tts.Voice> list=new ArrayList<>();
            if(all!=null)for(android.speech.tts.Voice voice:all)
                if("pt".equals(voice.getLocale().getLanguage()))list.add(voice);
            list.sort(Comparator.comparingInt((android.speech.tts.Voice v)->"BR".equals(v.getLocale().getCountry())?0:1)
                .thenComparingInt(v->-v.getQuality()).thenComparing(v->v.getName()));
            String[] labels=new String[list.size()+1];labels[0]="Padrão do Android";
            int selected=0;
            for(int i=0;i<list.size();i++){
                android.speech.tts.Voice v=list.get(i);
                labels[i+1]=v.getLocale().toLanguageTag()+" · "+(v.isNetworkConnectionRequired()?"Online":"Local")+"\n"+v.getName();
                if(v.getName().equals(voices().getString("ptVoice","")))selected=i+1;
            }
            int[] pick={selected};
            AlertDialog dlg=new AlertDialog.Builder(this).setTitle("Toque para ouvir · Vozes PT")
              .setSingleChoiceItems(labels,selected,(d,k)->{
                sample.stop();
                int r=k==0?sample.setLanguage(new Locale("pt","BR")):sample.setVoice(list.get(k-1));
                if(r<0){toast("Voz indisponível.");return;}
                pick[0]=k;
                String demo=new Narration("Kyle abriu a porta. A noite estava fria, mas ele sorriu.",voices().getString("names",Narration.DEFAULT)).audio;
                if(sample.speak(demo,0,null,"demo")<0)toast("Não foi possível ouvir essa voz.");
              }).setNegativeButton("Cancelar",null).setPositiveButton("Usar voz",(d,k)->{
                  voices().edit().putString("ptVoice",pick[0]==0?"":list.get(pick[0]-1).getName()).apply();resetVoice();
              }).create();
            dlg.setOnDismissListener(d->closeSample());dlg.show();
        }));
    }
    private Gemini pending;
    private boolean byGemini;
    private String lastIssue="";
    private String host(){
        if("Texto colado".equals(chapterTitle)||original.isEmpty()||!secureUrl(currentUrl))return "";
        return Uri.parse(currentUrl).getHost().toLowerCase(Locale.ROOT);
    }
    private boolean enabled(){
        String h=host();
        return !h.isEmpty()&&voices().contains("sealed")&&voices().getBoolean("gemini:"+h,false);
    }
    private void cancelGemini(){
        if(pending!=null)pending.cancel();
        pending=null;
    }
    private void aiMenu(){
        String h=host();
        if(h.isEmpty()){toast("Abra um capítulo do site no leitor.");return;}
        if(!voices().contains("sealed")){configure(h);return;}
        String[] options={enabled()?"Tentar Gemini novamente":"Ativar Gemini para "+h,"Usar tradutor local neste site","Trocar chave","Remover chave de todos os sites"};
        new AlertDialog.Builder(this).setTitle((enabled()?"Gemini · ":"Local · ")+h)
          .setItems(options,(d,i)->{
              if(!h.equals(host()))return;
              if(i==2){configure(h);return;}
              if(i==0&&!enabled()){
                  new AlertDialog.Builder(this).setTitle("Ativar neste site?")
                    .setMessage("Enviar automaticamente os capítulos de "+h+" ao Gemini em PT? Use somente um projeto gratuito sem faturamento. O Google pode usar os textos para melhorar produtos.")
                    .setNegativeButton("Cancelar",null).setPositiveButton("Ativar",(a,b)->{
                        if(h.equals(host())){voices().edit().putBoolean("gemini:"+h,true).apply();restartTranslation();}
                    }).show();return;
              }
              SharedPreferences.Editor edit=voices().edit();
              if(i==3){
                  edit.remove("sealed");
                  for(String k:voices().getAll().keySet())if(k.startsWith("gemini:"))edit.remove(k);
              }else edit.putBoolean("gemini:"+h,i==0);
              edit.apply();restartTranslation();
          }).show();
    }
    private void configure(String h){
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(22),dp(6),dp(22),0);
        Button link=new Button(this);link.setText("Abrir Google AI Studio");
        link.setOnClickListener(v->{
            try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://aistudio.google.com/apikey")));}
            catch(Exception e){toast("Abra aistudio.google.com/apikey no navegador.");}
        });
        EditText key=new EditText(this);key.setHint("Cole sua chave gratuita uma vez");
        key.setSingleLine(true);key.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        key.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        CheckBox free=new CheckBox(this);free.setText("Confirmei Free Tier sem faturamento");
        box.addView(link);box.addView(key);box.addView(free);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Gemini 3.1 Flash-Lite")
          .setMessage("Em PT, os capítulos de "+h+" serão enviados ao Google, que pode usá-los para melhorar produtos. Use um projeto sem cobrança. O app não verifica o plano. Sem cota, a tradução continua localmente.")
          .setView(box).setNegativeButton("Cancelar",null).setPositiveButton("Ativar",null).create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(!h.equals(host())){dialog.dismiss();toast("Abra a configuração no capítulo atual.");return;}
            String raw=key.getText().toString().trim();
            if(!free.isChecked()){toast("Confira o plano gratuito no AI Studio.");return;}
            if(raw.length()<24||raw.length()>512||!raw.matches("[A-Za-z0-9._~+/=-]+")||raw.startsWith("sk-")){
                key.setError("Confira a chave do Google AI Studio");return;
            }
            try{
                String encrypted=KeyVault.seal(raw);
                SharedPreferences.Editor edit=voices().edit();
                for(String k:voices().getAll().keySet())if(k.startsWith("gemini:"))edit.remove(k);
                edit.putString("sealed",encrypted).putBoolean("gemini:"+h,true).apply();
            }catch(Exception e){toast("Não foi possível proteger a chave no Android.");return;}
            key.setText("");dialog.dismiss();restartTranslation();
        });
    }
    private void restartTranslation(){
        cancelGemini();generation++;translating=false;byGemini=false;portugueseHeading="";lastIssue="";
        SpeechService.cancelPending();
        SpeechService service=SpeechService.active();
        if(service!=null&&service.wantsPlayback()){service.waitingForChapter();carry=true;}
        else if(service!=null){service.navigationFailed();carry=false;}
        preferPt=true;translated="";translatedFor="";
        getPreferences(MODE_PRIVATE).edit().putBoolean("prefer_pt",true).apply();
        if(!readerMode)showReader();else render(true);
        translate();updateMedia();
    }
    private void remoteTranslate(){
        final Gemini job=new Gemini();pending=job;
        final int token=generation;
        final String source=original,request=englishHeading+"\n\n"+source,secret=voices().getString("sealed","");
        final File dir=getCacheDir();
        setState("Gemini · preparando…");
        new Thread(()->{
            String value=ChapterCache.read(dir,request);
            String reason="";
            if(value==null&&!job.cancelled){
                try{
                    value=job.run(secret,request,(i,total)->main.post(()->{
                        if(pending==job&&preferPt&&readerMode)setState("Gemini · "+i+"/"+total);
                    }));
                    if(!job.cancelled)ChapterCache.save(dir,request,value);
                }catch(Gemini.Failure e){reason=e.getMessage();}
                catch(IOException e){reason="Conexão com Gemini falhou";}
                catch(java.security.GeneralSecurityException e){reason="Cadastre a chave novamente";}
                catch(Exception e){reason="Resposta inválida do Gemini";}
            }
            String result=value,issue=reason;
            main.post(()->{
                if(destroyed||pending!=job||job.cancelled||token!=generation||!source.equals(original))return;
                pending=null;
                if(result==null){
                    lastIssue=issue;
                    if(preferPt&&readerMode)toast(issue+" · usando tradução local");
                    localTranslate();return;
                }
                int cut=result.indexOf("\n\n");
                if(cut<1||cut+2>=result.length()){lastIssue="Resposta incompleta";localTranslate();return;}
                portugueseHeading=result.substring(0,cut);
                translating=false;translated=result.substring(cut+2);translatedFor=original;byGemini=true;
                if(preferPt&&readerMode){render(true);maybePlay();}
            });
        },"NovelReader-Gemini").start();
    }
    private void menu(){
        String[] labels={"Vozes PT · ouvir e escolher","Pronúncia dos nomes","Tradução · Gemini / local","Abrir outro endereço","Modo de leitura / página","Aumentar letra","Diminuir letra",dark?"Tema claro":"Tema escuro","Recarregar capítulo","Colar texto para ler","Continuar lendo","Ouvir do início","Buscar atualização · "+Updater.version(this)};
        new AlertDialog.Builder(this).setItems(labels,(d,n)->{
            switch(n-3){
                case -3:chooseVoice();break;
                case -2:namesDialog();break;
                case -1:aiMenu();break;
                case 0:addressDialog();break;case 1:toggleMode();break;
                case 2:readingSize=Math.min(32,readingSize+2);body.setTextSize(readingSize);break;
                case 3:readingSize=Math.max(14,readingSize-2);body.setTextSize(readingSize);break;
                case 4:marked=-2;dark=!dark;scroll.setBackgroundColor(dark?0xff1b1b1b:PAPER);body.setTextColor(dark?0xffe8e2d7:INK);break;
                case 5:load(currentUrl,false);break;
                case 6:pasteText();break;
                case 7:historyDialog();break;
                case 8:
                    if(original.isEmpty()){toast("Abra um capítulo primeiro.");break;}
                    requestedStart=0;followNow();anchor=TOP;placedAt=-1;scroll.scrollTo(0,0);
                    SpeechService active=SpeechService.active();
                    if(active!=null)active.navigationFailed();
                    if(!readerMode)showReader();
                    carry=false;queuedPlay=true;maybePlay();break;
                case 9:checkUpdate(true);break;
            }
            getPreferences(MODE_PRIVATE).edit().putFloat("font",readingSize).putBoolean("dark",dark).apply();
        }).show();
    }
    private boolean askingUpdate;
    private void checkUpdate(boolean manual){
        if(manual)toast("Procurando nova versão…");
        Updater.check((build,error)->{
            if(destroyed||!foreground||askingUpdate)return;
            if(build<=Updater.installed(this)){
                if(manual)toast(error!=null?error:"Você já está na versão mais nova.");
                return;
            }
            askingUpdate=true;
            new AlertDialog.Builder(this).setTitle("Nova versão disponível")
                .setMessage("Suas novels e configurações serão mantidas. A narração para durante a atualização.")
                .setNegativeButton("Depois",null).setPositiveButton("Atualizar",(d,i)->installUpdate(build))
                .setOnDismissListener(d->askingUpdate=false).show();
        });
    }
    private void installUpdate(int build){
        if(!Updater.allowed(this)){
            pendingBuild=build;
            toast("Ative a permissão para o Novel Reader e volte.");
            Updater.askPermission(this);return;
        }
        Updater.install(this,build,(percent,error)->{
            if(destroyed)return;
            if(error!=null)toast(error);
            else setState(percent<100?"Baixando atualização "+percent+"%":"Instalando atualização…");
        });
    }
    private int pendingBuild;
    private void pasteText(){
        EditText input=new EditText(this);input.setHint("Cole o texto do capítulo");input.setMinLines(5);input.setGravity(Gravity.TOP);
        new AlertDialog.Builder(this).setTitle("Ler texto fornecido por você").setView(input).setNegativeButton("Cancelar",null).setPositiveButton("Ler",(d,n)->{
            String s=input.getText().toString().trim();if(s.isEmpty())return;if(s.length()>160000){toast("Texto muito extenso para esta versão.");return;}
            if(SpeechService.active()!=null)SpeechService.active().stopReading();
            resetReading();generation++;carry=false;queuedPlay=false;restoringPlayback=false;original=Reading.normalize(s);translated="";translatedFor="";translating=false;
            
            chapterTitle="Texto colado";next="";prev="";showReader();if(preferPt)translate();
        }).show();
    }
    private static boolean secureUrl(String s){try{Uri u=Uri.parse(s);return "https".equalsIgnoreCase(u.getScheme())&&u.getHost()!=null&&!u.getHost().trim().isEmpty();}catch(Exception e){return false;}}
    private void load(String s,boolean continueAudio){loadInternal(s,continueAudio,false);}
    private void loadInternal(String s,boolean continueAudio,boolean preserve){
        final String raw=s.trim();
        final String value=raw.contains("://")?raw:"https://"+raw;
        if(!secureUrl(value)){toast("Informe um endereço HTTPS válido.");return;}
        resetReading();restoringPlayback=preserve;carry=continueAudio;requestedStart=continueAudio?0:-1;queuedPlay=false;requestedUrl=value;currentUrl=value;generation++;failedPage=false;stale=false;stay=false;loadTries=0;main.removeCallbacks(reload);
        if(!continueAudio&&!preserve&&SpeechService.active()!=null)SpeechService.active().stopReading();
        if(continueAudio&&SpeechService.active()!=null)SpeechService.active().waitingForChapter();
        original="";translated="";translating=false;showBrowser();setState("Carregando…");browser.loadUrl(value);updateMedia();
        main.postDelayed(()->{if(!destroyed&&original.isEmpty()&&carry&&Objects.equals(requestedUrl,value))cancelAuto("A página demorou a carregar. Abra o leitor para continuar.");},60000);
    }
    private void showBrowser(){
        if(readerMode&&!original.isEmpty()){
            saveReading();SpeechService.cancelPending();queuedPlay=false;carry=false;
            SpeechService a=SpeechService.active();if(a!=null)a.stopReading();
        }
        language.setText(original.isEmpty()?(preferPt?"PT":"EN"):"EN");
        immerse(false);showReturn(0);readerMode=false;scroll.setVisibility(View.GONE);modeButton.setSymbol("book");updateMedia();}
    private void showReader(){
        if(original.trim().isEmpty())return;
        readerMode=true;scroll.setVisibility(View.VISIBLE);modeButton.setSymbol("globe");render(false);updateMedia();
    }
    private void toggleMode(){
        if(readerMode)leaveReader();
        else if(!original.isEmpty())showReader();
        else{setState("Buscando texto…");extract(generation,0);}
    }
    private void extract(int token,int attempt){
        if(destroyed||token!=generation||failedPage||extractor.isEmpty()||!original.isEmpty())return;
        browser.evaluateJavascript(extractor,result->{
            if(destroyed||token!=generation||!original.isEmpty())return;
            try{
                Object x=new JSONTokener(result).nextValue();if(!(x instanceof String))throw new JSONException("Sem resposta");
                JSONObject data=new JSONObject((String)x);
                String status=data.optString("state");
                if(!"ok".equals(status)){
                    if("verify".equals(status)){
                        setState("Aguardando verificação do site");
                        main.postDelayed(()->{if(!destroyed&&token==generation&&original.isEmpty()&&carry)cancelAuto("Verificação necessária. Abra o leitor no celular.");},30000);
                        return;
                    }
                    if("too_long".equals(status)){setState("Capítulo muito extenso");cancelAuto("O texto excede o limite desta versão.");return;}
                    if(attempt<2){main.postDelayed(()->extract(token,attempt+1),900);return;}
                    if(carry&&loadTries<4){pageFailed("");return;}
                    setState("Texto não localizado · toque no livro");cancelAuto("Não encontrei o texto do capítulo.");return;
                }
                String address=data.optString("url");
                if(!secureUrl(address)||!Objects.equals(address,browser.getUrl()))return;
                String content=data.optString("text").trim();if(content.length()<500)throw new JSONException("Texto curto");
                currentUrl=address;chapterTitle=data.optString("title",urlTitle(address));
                if(chapterTitle.trim().isEmpty()||chapterTitle.length()>100)chapterTitle=urlTitle(address);
                List<String> path=Uri.parse(address).getPathSegments();
                chapterNumber=path.isEmpty()?"":path.get(path.size()-1);
                if(!chapterNumber.matches("[0-9]+"))chapterNumber="";
                englishHeading=Heading.format(chapterTitle,chapterNumber,false);
                chapterTitle=heading();
                original=Heading.stripRepeated(Reading.normalize(content),englishHeading);
                translated="";translatedFor="";restoringPlayback=false;
                next=data.optString("next");prev=data.optString("prev");
                getPreferences(MODE_PRIVATE).edit().putString("last_url",currentUrl).apply();
                rememberNovel();restoreReading();title.setText(chapterTitle);scroll.scrollTo(0,0);showReader();
                if(preferPt&&translated.isEmpty())translate();else maybePlay();
            }catch(Exception e){setState("Modo leitura indisponível");cancelAuto("Não consegui extrair o texto desta página.");}
        });
    }
    private void render(boolean maintain){
        if(!readerMode)return;
        if(maintain)saveReading();
        if(requestedStart==0)anchor=TOP;
        final int ticket=++layoutTicket;
        chapterTitle=heading();shown=pageText();
        language.setText(preferPt?"PT":"EN");language.setTextColor(preferPt?ACCENT:SECOND);
        title.setText(chapterTitle);
        if(shown.isEmpty()){
            positioning=false;body.setText(chapterTitle+"\n\nPreparando a tradução…");
            setState("Toque em PT para ler em inglês");return;
        }
        positioning=true;
        words=new Words(shown);sentences=new Sentences(shown,preferPt);marked=-1;markedSentence=-1;mark=null;
        body.setText(shown,TextView.BufferType.SPANNABLE);
        durationLabel();
        body.post(()->{
            if(ticket!=layoutTicket||destroyed)return;
            android.text.Layout l=body.getLayout();
            if(l!=null){
                jumpTo(l.getLineTop(l.getLineForOffset(anchor.in(shown))));
                placedAt=scroll.getScrollY();
            }
            positioning=false;
        });
    }
    private void changeLanguage(){
        SpeechService.cancelPending();
        SpeechService service=SpeechService.active();
        // A start request that was abandoned must not pull the page back to the beginning.
        if(!carry&&!queuedPlay)requestedStart=-1;
        if(readerMode&&service!=null&&service.isFor(chapterTitle,currentUrl,preferPt,shown))
            audioPlace=audioVisible(service.offset())?Reading.Place.of(shown,Math.min(shown.length(),service.offset())):null;
        if(!readerMode&&!original.isEmpty())preferPt=true;else preferPt=!preferPt;
        getPreferences(MODE_PRIVATE).edit().putBoolean("prefer_pt",preferPt).apply();
        language.setText(preferPt?"PT":"EN");
        if(original.isEmpty())return;
        if(service!=null&&!service.isWaiting()){
            if(service.wantsPlayback()){
                service.waitingForChapter();carry=true;
            }else service.navigationFailed();
        }
        if(!readerMode)showReader();else render(true);
        if(preferPt&&translated.isEmpty())translate();
        maybePlay();updateMedia();
    }
    private void translate(){
        if(original.isEmpty()||translating||!translated.isEmpty())return;
        translating=true;byGemini=false;lastIssue="";
        if(enabled()){remoteTranslate();return;}
        localTranslate();
    }
    private void localTranslate(){
        final int token=generation;
        final Reading.Parts parts=new Reading.Parts(original);
        translating=true;
        if(translator==null)translator=Translation.getClient(new TranslatorOptions.Builder().setSourceLanguage(TranslateLanguage.ENGLISH).setTargetLanguage(TranslateLanguage.PORTUGUESE).build());
        final Translator client=translator;
        client.downloadModelIfNeeded(new DownloadConditions.Builder().build())
            .addOnSuccessListener(v->translatePart(client,token,parts,0))
            .addOnFailureListener(e->translationFailed(token,client));
    }
    private boolean valid(int token,Translator client){return !destroyed&&token==generation&&client==translator;}
    private void translatePart(Translator c,int token,Reading.Parts parts,int i){
        if(!valid(token,c))return;
        if(i==parts.input.size()){
            translated=parts.result.toString();translating=false;
            if(translated.isEmpty()){translationFailed(token,c);return;}
            if(!"Texto colado".equals(chapterTitle)){
                recentTranslations.put(original,translated);
                if(recentTranslations.size()>6)recentTranslations.remove(recentTranslations.keySet().iterator().next());
            }
            if(preferPt&&readerMode){render(true);maybePlay();}
            return;
        }
        if(readerMode&&preferPt)setState("Traduzindo "+(100*i/parts.input.size())+"% · Local");
        c.translate(parts.input.get(i)).addOnSuccessListener(value->{
            if(!valid(token,c))return;
            if(value==null||value.trim().isEmpty()){translationFailed(token,c);return;}
            parts.add(i,value);translatePart(c,token,parts,i+1);
        }).addOnFailureListener(e->translationFailed(token,c));
    }
    private void translationFailed(int token,Translator c){
        if(!valid(token,c))return;translating=false;translated="";
        if(!preferPt)return;
        carry=false;queuedPlay=false;preferPt=false;render(true);setState("Tradução falhou · toque EN para tentar");
        SpeechService service=SpeechService.active();if(service!=null&&service.isWaiting())service.navigationFailed();
        toast("Tradução indisponível. Toque em EN para tentar novamente.");updateMedia();
    }
    private String neighbor(int d){
        String link=d>0?next:prev;if(secureUrl(link))return link;
        if("Texto colado".equals(chapterTitle))return "";
        Matcher m=Pattern.compile("^(https://[^?#]*?/)([0-9]+)(/?)([?#].*)?$").matcher(currentUrl);
        if(!m.matches())return "";
        try{long n=Long.parseLong(m.group(2));if(n+d<1||n>Integer.MAX_VALUE)return "";return m.group(1)+(n+d)+m.group(3)+(m.group(4)==null?"":m.group(4));}catch(Exception e){return "";}
    }
    private void navigate(int direction,boolean fromMedia){
        if(original.trim().isEmpty()){cancelAuto("Abra um capítulo primeiro");return;}
        String url=neighbor(direction);if(url.trim().isEmpty()){cancelAuto("Não encontrei outro capítulo");return;}
        SpeechService s=SpeechService.active();
        load(url,s!=null&&(fromMedia||s.wantsPlayback()));
    }
    @Override public boolean onChapterRequested(int direction){
        if(destroyed||original.trim().isEmpty()||neighbor(direction).trim().isEmpty())return false;
        navigate(direction,true);return true;
    }
    private void cancelAuto(String msg){
        carry=false;queuedPlay=false;SpeechService s=SpeechService.active();
        if(s!=null&&s.isWaiting())s.navigationFailed();
        if(foreground)toast(msg);updateMedia();
    }
    private void playPause(){
        SpeechService s=SpeechService.active();
        if(s!=null&&s.isWaiting()&&carry){s.toggle();return;}
        if(original.trim().isEmpty()){toast("Abra um capítulo no modo leitura.");return;}
        if(!readerMode){showReader();if(preferPt&&translated.isEmpty())translate();}
        if(s!=null&&s.isFor(chapterTitle,currentUrl,preferPt,shown)){
            if(!s.wantsPlayback()){followNow();marked=-2;}
            s.toggle();return;
        }
        if(queuedPlay){queuedPlay=false;updateMedia();return;}
        queuedPlay=true;maybePlay();
    }
    private void maybePlay(){
        if(!readerMode||original.trim().isEmpty()||(!carry&&!queuedPlay))return;
        if(preferPt&&translated.trim().isEmpty()){translate();updateMedia();return;}
        boolean pt=preferPt;String content=shown;
        if(content.isEmpty())return;
        int begin=requestedStart>=0?requestedStart:resumeStart();
        audioPlace=null;followNow();marked=-2;
        SpeechService s=SpeechService.active();
        if(carry){
            carry=false;queuedPlay=false;requestedStart=-1;
            if(s!=null&&s.isWaiting()){s.acceptChapter(currentUrl,chapterTitle,content,pt,!neighbor(-1).trim().isEmpty(),!neighbor(1).trim().isEmpty(),begin);}
        }else if(queuedPlay){
            if(s==null&&!foreground)return;
            queuedPlay=false;requestedStart=-1;
            if(s!=null)s.startChapter(currentUrl,chapterTitle,content,pt,!neighbor(-1).trim().isEmpty(),!neighbor(1).trim().isEmpty(),begin);
            else if(foreground){
                Intent i=new Intent(this,SpeechService.class).setAction(SpeechService.START).putExtra("url",currentUrl).putExtra("title",chapterTitle).putExtra("text",content).putExtra("pt",pt).putExtra("prev",!neighbor(-1).trim().isEmpty()).putExtra("next",!neighbor(1).trim().isEmpty());
                i.putExtra("begin",begin);i.putExtra("serial",SpeechService.nextRequest());startForegroundService(i);
            }
        }
        updateMedia();
    }
    @Override public void onMediaChanged(){if(!destroyed)updateMedia();}
    private void updateMedia(){
        if(playButton==null)return;
        rateButton.setText(Words.label(rate()));
        SpeechService s=SpeechService.active();
        boolean busy=queuedPlay||(s!=null&&s.wantsPlayback());
        playButton.setSymbol(busy?"pause":"play");
        playButton.setContentDescription(busy?"Pausar":"Ouvir capítulo");
        previousButton.setAlpha(original.trim().isEmpty()||neighbor(-1).trim().isEmpty()?.35f:1);
        nextButton.setAlpha(original.trim().isEmpty()||neighbor(1).trim().isEmpty()?.35f:1);
    }
    @Override protected void onResume(){super.onResume();foreground=true;main.post(tick);SpeechService.attach(this);maybePlay();updateMedia();
        if(pendingBuild>0){
            int build=pendingBuild;pendingBuild=0;
            if(Updater.allowed(this))installUpdate(build);
        }
    }
    @Override protected void onPause(){saveReading();foreground=false;main.removeCallbacks(tick);super.onPause();}
    @Override public void onBackPressed(){if(immersed)immerse(false);else if(readerMode)leaveReader();else if(browser.canGoBack())browser.goBack();else super.onBackPressed();}
    @Override protected void onDestroy(){
        destroyed=true;cancelGemini();closeSample();main.removeCallbacksAndMessages(null);SpeechService.detach(this);
        if(translator!=null)translator.close();if(browser!=null)browser.destroy();super.onDestroy();
    }
    private final class Glyph extends View {
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);private String symbol;
        Glyph(String s,String description){super(MainActivity.this);symbol=s;setContentDescription(description);setClickable(true);setFocusable(true);setBackground(new android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x22000000),null,fill(0xffffffff,24)));}
        void setSymbol(String s){symbol=s;invalidate();}
        private void segment(Canvas c,float x,float y,float a,float b){c.drawLine(x,y,a,b,p);}
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);c.save();c.translate(getWidth()/2f,getHeight()/2f);float density=getResources().getDisplayMetrics().density;c.scale(density,density);p.setColor(INK);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.9f);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
            if(symbol.equals("up")||symbol.equals("down")){
                int sign=symbol.equals("up")?-1:1;
                p.setStyle(Paint.Style.FILL);p.setColor(0xff155cc1);c.drawCircle(0,0,22,p);
                p.setStyle(Paint.Style.STROKE);p.setColor(Color.WHITE);p.setStrokeWidth(2.3f);
                segment(c,0,sign*10,0,-sign*5);segment(c,0,sign*10,-7,sign*3);segment(c,0,sign*10,7,sign*3);
                for(int i=-2;i<=2;i++)segment(c,i*4,-sign*12,i*4,-sign*(i==0?9:Math.abs(i)==1?6:10));
            }else if(symbol.equals("play")||symbol.equals("pause")){
                p.setStyle(Paint.Style.FILL);p.setColor(ACCENT);c.drawCircle(0,0,21,p);p.setColor(0xffffffff);
                if(symbol.equals("play")){Path t=new Path();t.moveTo(-6,-10);t.lineTo(10,0);t.lineTo(-6,10);t.close();c.drawPath(t,p);}
                else{c.drawRoundRect(-7,-9,-2,9,1,1,p);c.drawRoundRect(2,-9,7,9,1,1,p);}
            }else if(symbol.equals("back")||symbol.equals("previous")||symbol.equals("next")){
                int d=symbol.equals("next")?1:-1;segment(c,-10*d,0,10*d,0);segment(c,10*d,0,2*d,-8);segment(c,10*d,0,2*d,8);
            }else if(symbol.equals("stop")){p.setStyle(Paint.Style.FILL);c.drawRoundRect(-7,-7,7,7,2,2,p);}
            else if(symbol.equals("refresh")){c.drawArc(-9,-9,9,9,36,279,false,p);segment(c,6.36f,-6.36f,0.36f,-6.36f);segment(c,6.36f,-6.36f,6.36f,-12.36f);}
            else if(symbol.equals("book")){c.drawRoundRect(-10,-9,10,9,2,2,p);segment(c,0,-9,0,9);segment(c,-7,-4,-3,-4);segment(c,3,-4,7,-4);}
            else if(symbol.equals("globe")){c.drawCircle(0,0,10,p);c.drawOval(-5,-10,5,10,p);segment(c,-10,0,10,0);}
            else if(symbol.equals("more")){p.setStyle(Paint.Style.FILL);for(int i=-1;i<=1;i++)c.drawCircle(0,i*6,1.8f,p);}
            c.restore();
        }
    }
}
