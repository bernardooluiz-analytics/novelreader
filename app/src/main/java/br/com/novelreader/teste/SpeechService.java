package br.com.novelreader.teste;

import android.app.*;
import android.content.*;
import android.media.*;
import android.media.session.*;
import android.os.*;
import android.speech.tts.*;
import android.util.Log;
import android.widget.Toast;
import java.io.File;
import java.lang.ref.WeakReference;
import java.util.*;

/**
 * A native media session presents each chapter as a media item. The text is synthesized in blocks
 * that end at a sentence, and the following block is prepared while the current one is playing.
 */
public final class SpeechService extends Service {
    static final String START="br.com.novelreader.teste.START", NEXT="br.com.novelreader.teste.NEXT", PREV="br.com.novelreader.teste.PREV";
    private static final String PLAY="br.com.novelreader.teste.PLAY", PAUSE="br.com.novelreader.teste.PAUSE", STOP="br.com.novelreader.teste.STOP";
    private static final String CHANNEL="novel_reader_playback", TAG="NovelReader"; private static final int ID=19;
    private static final int ATTEMPTS=4, SYNTHESIS_TIMEOUT=25000, WATCH=4000;
    interface Listener { boolean onChapterRequested(int direction); void onMediaChanged(); }
    private static WeakReference<Listener> listener=new WeakReference<>(null);
    private static SpeechService instance;
    private static int serial;
    static int nextRequest(){return ++serial;}
    static void cancelPending(){++serial;}
    static SpeechService active(){return instance;}
    static void attach(Listener l){listener=new WeakReference<>(l);}
    static void detach(Listener l){if(listener.get()==l)listener.clear();}

    /** One narrated block: its audio file, its player and the timing of its words. */
    private final class Clip {
        final int index;
        final List<int[]> timing=new ArrayList<>();
        String id="";
        int attempt=0,hz=0;
        boolean synthesized,prepared;
        File file;MediaPlayer player;Narration narration;Words.Clock clock;
        final Runnable timeout=()->retry(this,"tempo esgotado");
        Clip(int index){this.index=index;}
        void release(){
            main.removeCallbacks(timeout);id="";prepared=false;synthesized=false;clock=null;timing.clear();hz=0;
            if(player!=null){player.release();player=null;}
            if(file!=null){file.delete();file=null;}
        }
    }

    private final Handler main=new Handler(Looper.getMainLooper());
    private TextToSpeech tts;private MediaSession session;private AudioManager audio;private PowerManager.WakeLock wake;
    private AudioFocusRequest focus;
    private SpeechBlocks chunks;
    private Clip current,upcoming;
    private String title="Novel Reader",url="",status="Preparando narração…",spoken="";
    private boolean pt=true,hasPrev=false,hasNext=false,ready=false,dead=false,started=false,wanted=false,waiting=false,interrupted=false,noLanguage=false;
    private int index=0,utterance=0,engine=0;
    private float speed=1f;
    private int watchedAt=-1,stuck=0;

    private final BroadcastReceiver unplugged=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent i){if(wanted&&!waiting)pause();}
    };
    private final Runnable watchdog=new Runnable(){
        @Override public void run(){
            if(dead)return;
            watch();main.postDelayed(this,WATCH);
        }
    };

    private boolean empty(){return chunks==null||chunks.isEmpty();}
    int offset(){
        if(empty()||index>=chunks.size())return 0;
        int start=chunks.starts.get(index);
        Clip c=current;
        if(c==null||!c.prepared||c.player==null||c.narration==null)return start;
        int ms=c.player.getCurrentPosition(),duration=c.player.getDuration();
        if(duration<=0)return start;
        if(ms>=duration)return start+chunks.texts.get(index).length();
        if(c.clock==null)c.clock=new Words.Clock(c.narration.audio,c.timing,c.hz,duration);
        return start+c.narration.offsets[c.clock.offset(ms)];
    }
    void changeSpeed(){
        if(dead||current==null||!current.prepared||!wanted||!current.player.isPlaying())return;
        applySpeed();refresh(PlaybackState.STATE_PLAYING);
    }
    private void applySpeed(){
        float next=getSharedPreferences("voice",MODE_PRIVATE).getInt("rate",Words.DEFAULT)/10f;
        try{
            current.player.setPlaybackParams(new PlaybackParams().allowDefaults().setPitch(1f).setSpeed(next));
            speed=next;
        }catch(IllegalArgumentException|IllegalStateException e){
            getSharedPreferences("voice",MODE_PRIVATE).edit().putInt("rate",Math.round(speed*10)).apply();
            Toast.makeText(this,"Velocidade indisponível neste aparelho.",Toast.LENGTH_SHORT).show();
        }
    }
    void seekWord(int offset){
        if(dead||waiting||empty()||offset<0||offset>=spoken.length())return;
        rebuild(offset);
    }
    boolean isFor(String t,String u,boolean desired,String target){
        return !waiting&&!empty()&&title.equals(t)&&Reading.matches(url,u,pt,desired,spoken,target);
    }
    void stopReading(){if(!dead){wanted=false;waiting=false;chunks=null;clearAudio();stopSelf();}}
    boolean inPortuguese(){return pt;}
    boolean isWaiting(){return waiting;}
    String currentUrl(){return url;}
    boolean wantsPlayback(){return wanted;}

    @Override public void onCreate(){
        super.onCreate();instance=this;
        audio=(AudioManager)getSystemService(AUDIO_SERVICE);
        focus=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(voiceAttributes())
            .setAcceptsDelayedFocusGain(true).setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener(this::focusChanged,main).build();
        wake=((PowerManager)getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"NovelReader:audio");
        wake.setReferenceCounted(false);
        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel(CHANNEL,"Leitura",NotificationManager.IMPORTANCE_LOW));
        session=new MediaSession(this,"NovelReader");session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS|MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
        session.setSessionActivity(activityIntent());session.setCallback(new MediaSession.Callback(){
            @Override public void onPlay(){play();}
            @Override public void onPause(){pause();}
            @Override public void onStop(){stopSelf();}
            @Override public void onSkipToNext(){requestChapter(1);}
            @Override public void onSkipToPrevious(){requestChapter(-1);}
        },main);
        session.setActive(true);
        registerReceiver(unplugged,new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
        File[] old=getCacheDir().listFiles(f->f.getName().startsWith("nr-voice-"));
        if(old!=null)for(File f:old)f.delete();
        connectVoice();
        main.postDelayed(watchdog,WATCH);
    }
    private static AudioAttributes voiceAttributes(){
        return new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
    }

    // ---------- Voice engine ----------

    /** Also used to reconnect when the engine process died or stopped answering. */
    private void connectVoice(){
        ready=false;
        if(tts!=null){tts.stop();tts.shutdown();}
        final int token=++engine;
        main.postDelayed(()->{if(!dead&&token==engine&&!ready)giveUp("A voz do Android não respondeu. Toque em ▶ para tentar de novo.");},15000);
        tts=new TextToSpeech(this,code->main.post(()->{
            if(dead||token!=engine)return;
            if(code!=TextToSpeech.SUCCESS){giveUp("Não foi possível iniciar a voz.");return;}
            tts.setSpeechRate(1f);
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener(){
                @Override public void onStart(String id){}
                @Override public void onBeginSynthesis(String id,int rate,int format,int channels){
                    main.post(()->{Clip c=find(id);if(c!=null)c.hz=rate;});
                }
                @Override public void onRangeStart(String id,int start,int end,int frame){
                    main.post(()->{
                        Clip c=find(id);
                        if(c!=null&&frame>=0&&(c.timing.isEmpty()||frame>c.timing.get(c.timing.size()-1)[0]))c.timing.add(new int[]{frame,start});
                    });
                }
                @Override public void onDone(String id){main.post(()->synthesized(find(id)));}
                @Override public void onError(String id){onError(id,-1);}
                @Override public void onError(String id,int code){main.post(()->retry(find(id),"voz "+code));}
            });
            ready=true;
            if(empty()||waiting)return;
            if(current==null)loadChunk(index);
            else{
                if(!current.synthesized)synthesize(current);
                if(upcoming!=null&&!upcoming.synthesized)synthesize(upcoming);
            }
        }));
    }
    private Clip find(String id){
        if(dead||id==null||id.isEmpty())return null;
        if(current!=null&&id.equals(current.id))return current;
        if(upcoming!=null&&id.equals(upcoming.id))return upcoming;
        return null;
    }
    private void synthesize(Clip c){
        c.release();
        if(!ready)return;
        int lang=tts.setLanguage(pt?new Locale("pt","BR"):Locale.US);
        if(lang==TextToSpeech.LANG_MISSING_DATA||lang==TextToSpeech.LANG_NOT_SUPPORTED){
            // Also reported when the engine has just crashed, so reconnect before believing it.
            noLanguage=true;main.post(()->retry(c,"idioma indisponível"));return;
        }
        noLanguage=false;
        SharedPreferences prefs=getSharedPreferences("voice",MODE_PRIVATE);
        String name=pt?prefs.getString("ptVoice",""):"";
        // After repeated failures of the chosen voice, the block is read with the default one instead of stopping.
        if(!name.isEmpty()&&c.attempt<2){
            Set<Voice> voices=tts.getVoices();
            if(voices!=null)for(Voice v:voices)if("pt".equals(v.getLocale().getLanguage())&&name.equals(v.getName())){tts.setVoice(v);break;}
        }
        String text=chunks.texts.get(c.index);
        c.narration=new Narration(text,pt?prefs.getString("names",Narration.DEFAULT):"");
        if(c.narration.audio.length()>=TextToSpeech.getMaxSpeechInputLength())c.narration=new Narration(text,"");
        c.id="nr"+(++utterance);
        c.file=new File(getCacheDir(),"nr-voice-"+System.nanoTime()+".wav");
        main.postDelayed(c.timeout,SYNTHESIS_TIMEOUT);
        if(tts.synthesizeToFile(c.narration.audio,new Bundle(),c.file,c.id)==TextToSpeech.ERROR)main.post(()->{if(c==current||c==upcoming)retry(c,"motor recusou");});
    }
    private void retry(Clip c,String why){
        if(dead||waiting||c==null||(c!=current&&c!=upcoming)||c.prepared)return;
        c.attempt++;
        Log.w(TAG,"Trecho "+c.index+" tentativa "+c.attempt+": "+why);
        c.release();
        if(c.attempt>=ATTEMPTS){
            if(c==upcoming){upcoming=null;return;}
            giveUp(noLanguage?"Instale a voz "+(pt?"Português (Brasil)":"Inglês")+" nas configurações do Android.":"A voz falhou. Toque em ▶ para tentar de novo.");return;
        }
        if(c.attempt>=2){connectVoice();return;}
        main.postDelayed(()->{if(!dead&&(c==current||c==upcoming)&&!c.synthesized&&c.id.isEmpty())synthesize(c);},400);
    }
    private void synthesized(Clip c){
        if(dead||waiting||c==null||c.synthesized||c.file==null)return;
        main.removeCallbacks(c.timeout);
        if(c.file.length()<=44){retry(c,"áudio vazio");return;}
        c.synthesized=true;
        try{
            MediaPlayer p=new MediaPlayer();c.player=p;
            p.setAudioAttributes(voiceAttributes());
            p.setWakeMode(this,PowerManager.PARTIAL_WAKE_LOCK);p.setDataSource(c.file.getAbsolutePath());
            p.setOnPreparedListener(x->{
                if(x!=c.player||dead)return;
                c.prepared=true;
                if(c!=current)return;
                if(wanted){if(!interrupted)play();}
                else{status="Pausado";refresh(PlaybackState.STATE_PAUSED);}
            });
            p.setOnCompletionListener(x->{if(x==c.player&&c==current&&!dead&&wanted)advance();});
            p.setOnErrorListener((x,a,b)->{
                if(x!=c.player||dead)return true;
                Log.w(TAG,"Player "+a+"/"+b);
                boolean playing=c==current&&c.prepared;int at=offset();
                c.prepared=false;
                if(playing&&c.attempt<ATTEMPTS)rebuild(Math.min(at,spoken.length()-1));else retry(c,"player");
                return true;
            });
            p.prepareAsync();
        }catch(Exception e){c.synthesized=false;retry(c,"arquivo");return;}
        if(c==current)prefetch();
    }
    private void prefetch(){
        if(dead||waiting||upcoming!=null||empty()||index+1>=chunks.size())return;
        upcoming=new Clip(index+1);synthesize(upcoming);
    }
    private void advance(){
        if(index+1<chunks.size()){
            Clip next=upcoming;
            if(next==null||next.index!=index+1){loadChunk(index+1);return;}
            current.release();current=next;upcoming=null;index=next.index;watchedAt=-1;stuck=0;
            if(current.prepared)play();
            else{status="Preparando áudio…";refresh(PlaybackState.STATE_BUFFERING);}
            if(current!=null&&current.synthesized)prefetch();
        }else if(hasNext)requestChapter(1);
        else{wanted=false;unlock();status="Fim do capítulo";refresh(PlaybackState.STATE_PAUSED);audio.abandonAudioFocusRequest(focus);}
    }
    /** Restarts from the current word when the player silently stops moving. */
    private void watch(){
        if(!wanted||waiting||interrupted||current==null||!current.prepared||current.player==null){watchedAt=-1;stuck=0;return;}
        lock();
        int at=current.player.getCurrentPosition();
        stuck=at==watchedAt?stuck+1:0;watchedAt=at;
        if(stuck<2)return;
        Log.w(TAG,"Player parado em "+at);
        stuck=0;watchedAt=-1;
        int from=offset();
        if(from>=chunks.starts.get(index)+chunks.texts.get(index).length())advance();else rebuild(from);
    }

    // ---------- Chapters ----------

    @Override public int onStartCommand(Intent i,int flags,int serviceId){
        if(i==null){stopSelf();return START_NOT_STICKY;}
        String action=i.getAction();
        if(START.equals(action)){
            if(!started){startForeground(ID,notification());started=true;}
            if(i.getIntExtra("serial",-1)!=serial){if(empty()&&!waiting)stopSelf(serviceId);return START_NOT_STICKY;}
            startChapter(i.getStringExtra("url"),i.getStringExtra("title"),i.getStringExtra("text"),i.getBooleanExtra("pt",true),i.getBooleanExtra("prev",false),i.getBooleanExtra("next",false),i.getIntExtra("begin",0));
        }else if(started){
            if(NEXT.equals(action))requestChapter(1);else if(PREV.equals(action))requestChapter(-1);
            else if(PLAY.equals(action))play();else if(PAUSE.equals(action))pause();else if(STOP.equals(action))stopSelf();
        }else stopSelf();
        return START_NOT_STICKY;
    }
    void startChapter(String u,String t,String text,boolean portuguese,boolean prev,boolean next,int begin){
        wanted=true;interrupted=false;acceptChapter(u,t,text,portuguese,prev,next,begin);
    }
    void acceptChapter(String u,String t,String text,boolean portuguese,boolean prev,boolean next,int begin){
        if(dead)return;
        waiting=false;url=u==null?"":u;title=t==null?"Novel Reader":t;pt=portuguese;hasPrev=prev;hasNext=next;
        spoken=text==null?"":text;
        rebuild(begin<0||begin>=spoken.length()?0:begin);
    }
    private void rebuild(int begin){
        chunks=new SpeechBlocks(spoken,Math.max(0,begin),pt);index=0;
        if(chunks.isEmpty()){giveUp("Capítulo sem texto.");return;}
        loadChunk(0);
    }
    void waitingForChapter(){
        if(dead)return;
        waiting=true;clearAudio();lock();status="Carregando capítulo…";refresh(PlaybackState.STATE_BUFFERING);
    }
    void navigationFailed(){
        if(dead)return;
        waiting=false;wanted=false;interrupted=false;chunks=null;clearAudio();unlock();
        status="Abra o leitor para continuar";refresh(PlaybackState.STATE_PAUSED);audio.abandonAudioFocusRequest(focus);
    }
    private void requestChapter(int direction){
        if(dead||waiting||empty())return;
        if(direction>0&&!hasNext||direction<0&&!hasPrev){pause();return;}
        Listener l=listener.get();wanted=true;waitingForChapter();
        if(l==null||!l.onChapterRequested(direction))navigationFailed();
    }
    /** Renewed by the watchdog, so a forgotten lock always expires. */
    private void lock(){if(wanted&&wake!=null)wake.acquire(180000L);}
    private void unlock(){if(wake!=null&&wake.isHeld())wake.release();}
    private void clearAudio(){
        speed=1f;watchedAt=-1;stuck=0;
        Clip a=current,b=upcoming;current=null;upcoming=null;
        if(tts!=null)tts.stop();
        if(a!=null)a.release();if(b!=null)b.release();
    }
    private void loadChunk(int position){
        if(dead)return;
        clearAudio();index=position;status="Preparando áudio…";refresh(PlaybackState.STATE_BUFFERING);
        lock();current=new Clip(position);
        if(ready)synthesize(current);
    }

    // ---------- Playback ----------

    private void focusChanged(int change){
        if(dead)return;
        if(change==AudioManager.AUDIOFOCUS_GAIN){
            if(interrupted){interrupted=false;if(wanted)play();}
        }else if(change==AudioManager.AUDIOFOCUS_LOSS)pause();
        else if(wanted&&!interrupted){
            // Notification, GPS or call: continue by itself afterwards, going back a little.
            interrupted=true;
            if(current!=null&&current.prepared&&current.player.isPlaying()){
                current.player.pause();
                current.player.seekTo(Math.max(0,current.player.getCurrentPosition()-1200));
            }
            status="Aguardando outro som…";refresh(PlaybackState.STATE_BUFFERING);
        }
    }
    void toggle(){if(wanted)pause();else play();}
    private void play(){
        if(dead)return;
        if(!waiting&&empty()){status="Abra o leitor para continuar";wanted=false;refresh(PlaybackState.STATE_PAUSED);return;}
        wanted=true;interrupted=false;lock();
        if(waiting){refresh(PlaybackState.STATE_BUFFERING);return;}
        if(current==null){if(!ready)connectVoice();loadChunk(index);return;}
        if(!current.prepared||current.player==null){refresh(PlaybackState.STATE_BUFFERING);return;}
        int granted=audio.requestAudioFocus(focus);
        if(granted==AudioManager.AUDIOFOCUS_REQUEST_DELAYED){interrupted=true;status="Aguardando outro som…";refresh(PlaybackState.STATE_BUFFERING);return;}
        if(granted!=AudioManager.AUDIOFOCUS_REQUEST_GRANTED){
            wanted=false;unlock();status="Áudio ocupado";refresh(PlaybackState.STATE_PAUSED);return;
        }
        MediaPlayer p=current.player;
        if(p.getDuration()>0&&p.getCurrentPosition()>=p.getDuration()-100){loadChunk(index==chunks.size()-1?0:index+1);return;}
        p.start();applySpeed();status="Lendo · "+(pt?"Português":"English");refresh(PlaybackState.STATE_PLAYING);
    }
    private void pause(){
        if(dead)return;wanted=false;interrupted=false;
        if(current!=null&&current.prepared&&current.player!=null&&current.player.isPlaying())current.player.pause();
        unlock();status=waiting?"Carregando capítulo…":"Pausado";refresh(PlaybackState.STATE_PAUSED);audio.abandonAudioFocusRequest(focus);
    }
    private void refresh(int state){
        if(dead)return;
        long position=current!=null&&current.prepared&&current.player!=null?current.player.getCurrentPosition():0;
        long actions=PlaybackState.ACTION_PLAY_PAUSE|PlaybackState.ACTION_PLAY|PlaybackState.ACTION_PAUSE|PlaybackState.ACTION_STOP;
        if(hasNext)actions|=PlaybackState.ACTION_SKIP_TO_NEXT;if(hasPrev)actions|=PlaybackState.ACTION_SKIP_TO_PREVIOUS;
        // Do not advertise the duration of an individual audio chunk as the whole chapter.
        session.setMetadata(new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE,title).putString(MediaMetadata.METADATA_KEY_ARTIST,"Novel Reader").build());
        session.setPlaybackState(new PlaybackState.Builder().setActions(actions).setState(state,position,state==PlaybackState.STATE_PLAYING?speed:0f).build());
        if(started)getSystemService(NotificationManager.class).notify(ID,notification());
        Listener l=listener.get();if(l!=null)l.onMediaChanged();
    }
    private Notification notification(){
        boolean playing=wanted;
        return new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.ic_media_play).setContentTitle(title).setContentText(status)
            .setContentIntent(activityIntent()).setVisibility(Notification.VISIBILITY_PUBLIC).setOngoing(playing).setOnlyAlertOnce(true)
            .addAction(new Notification.Action.Builder(android.R.drawable.ic_media_previous,"Anterior",command(PREV,1)).build())
            .addAction(new Notification.Action.Builder(playing?android.R.drawable.ic_media_pause:android.R.drawable.ic_media_play,playing?"Pausar":"Ouvir",command(playing?PAUSE:PLAY,2)).build())
            .addAction(new Notification.Action.Builder(android.R.drawable.ic_media_next,"Próximo",command(NEXT,3)).build())
            .setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken()).setShowActionsInCompactView(0,1,2)).build();
    }
    private PendingIntent activityIntent(){return PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);}
    private PendingIntent command(String s,int code){return PendingIntent.getService(this,code,new Intent(this,SpeechService.class).setAction(s),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);}
    /** Pauses but keeps the chapter and the position, so Play tries again from the same place. */
    private void giveUp(String message){
        if(dead)return;
        Log.w(TAG,message);
        wanted=false;interrupted=false;clearAudio();unlock();
        Toast.makeText(this,message,Toast.LENGTH_LONG).show();status=message;refresh(PlaybackState.STATE_PAUSED);
        audio.abandonAudioFocusRequest(focus);
    }
    @Override public void onDestroy(){
        dead=true;instance=null;main.removeCallbacksAndMessages(null);clearAudio();unlock();if(tts!=null){tts.shutdown();tts=null;}
        unregisterReceiver(unplugged);
        audio.abandonAudioFocusRequest(focus);
        if(session!=null){session.setActive(false);session.release();}
        stopForeground(STOP_FOREGROUND_REMOVE);Listener l=listener.get();if(l!=null)l.onMediaChanged();super.onDestroy();
    }
    @Override public IBinder onBind(Intent i){return null;}
}
