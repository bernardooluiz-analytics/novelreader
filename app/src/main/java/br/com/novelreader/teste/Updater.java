package br.com.novelreader.teste;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import java.io.*;
import java.net.URL;
import java.util.regex.*;
import javax.net.ssl.HttpsURLConnection;

/**
 * Looks for a newer release on GitHub and installs it. Android itself refuses any package
 * that is not signed with the same key as the installed application.
 */
final class Updater {
    static final String REPO="https://github.com/bernardooluiz-analytics/novelreader";
    private static final Pattern TAG=Pattern.compile("/releases/tag/build-([0-9]{1,9})$");
    private static final String DONE="br.com.novelreader.teste.INSTALL";
    interface Found {void result(int build,String error);}
    interface Progress {void at(int percent,String error);}
    private static boolean busy;

    /** The number in a release address, or 0. */
    static int build(String location){
        Matcher m=TAG.matcher(location==null?"":location);
        return m.find()?Integer.parseInt(m.group(1)):0;
    }
    static long installed(Context c){
        try{
            PackageInfo p=c.getPackageManager().getPackageInfo(c.getPackageName(),0);
            return Build.VERSION.SDK_INT>=28?p.getLongVersionCode():p.versionCode;
        }catch(PackageManager.NameNotFoundException e){return Long.MAX_VALUE;}
    }
    static String version(Context c){
        try{return c.getPackageManager().getPackageInfo(c.getPackageName(),0).versionName;}
        catch(PackageManager.NameNotFoundException e){return "?";}
    }
    /** The public page redirects to the latest release. It has no per-hour limit, unlike the API. */
    static void check(Found found){
        Handler main=new Handler(Looper.getMainLooper());
        new Thread(()->{
            int build=0;String error=null;
            try{
                HttpsURLConnection c=(HttpsURLConnection)new URL(REPO+"/releases/latest").openConnection();
                try{
                    c.setInstanceFollowRedirects(false);c.setConnectTimeout(10000);c.setReadTimeout(10000);
                    int status=c.getResponseCode();
                    if(status>=300&&status<400)build=build(c.getHeaderField("Location"));
                    else if(status!=404)error="GitHub respondeu "+status;
                }finally{c.disconnect();}
            }catch(IOException e){error="Sem conexão com o GitHub";}
            int b=build;String e=error;
            main.post(()->found.result(b,e));
        },"NovelReader-Update").start();
    }
    static boolean allowed(Context c){return c.getPackageManager().canRequestPackageInstalls();}
    static void askPermission(Activity a){
        a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+a.getPackageName())));
    }
    static void install(Context context,int build,Progress progress){
        if(busy)return;
        busy=true;
        Context app=context.getApplicationContext();
        Handler main=new Handler(Looper.getMainLooper());
        new Thread(()->{
            String error=null;
            File apk=new File(app.getCacheDir(),"nr-update.apk");
            try{
                download(REPO+"/releases/download/build-"+build+"/NovelReader.apk",apk,p->main.post(()->progress.at(p,null)));
                PackageInfo info=app.getPackageManager().getPackageArchiveInfo(apk.getPath(),0);
                if(info==null||!app.getPackageName().equals(info.packageName)||info.versionCode<=installed(app))throw new IOException("Arquivo de atualização inválido");
                commit(app,apk);
            }catch(Exception e){error=e.getMessage()==null?"Falha na atualização":e.getMessage();}
            finally{apk.delete();busy=false;}
            String e=error;
            main.post(()->progress.at(e==null?100:-1,e));
        },"NovelReader-Install").start();
    }
    private interface Step {void at(int percent);}
    private static void download(String address,File target,Step step)throws IOException{
        HttpsURLConnection c=(HttpsURLConnection)new URL(address).openConnection();
        try{
            c.setConnectTimeout(15000);c.setReadTimeout(30000);
            if(c.getResponseCode()!=200)throw new IOException("Download indisponível ("+c.getResponseCode()+")");
            long total=c.getContentLengthLong(),done=0;int last=-1;
            if(total>400000000L)throw new IOException("Arquivo grande demais");
            try(InputStream in=c.getInputStream();OutputStream out=new FileOutputStream(target)){
                byte[] buffer=new byte[65536];int n;
                while((n=in.read(buffer))!=-1){
                    out.write(buffer,0,n);done+=n;
                    int percent=total>0?(int)(99*done/total):0;
                    if(percent!=last){last=percent;step.at(percent);}
                }
            }
            if(total>0&&done!=total)throw new IOException("Download incompleto");
        }finally{c.disconnect();}
    }
    private static void commit(Context app,File apk)throws IOException{
        PackageInstaller installer=app.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params=new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(app.getPackageName());params.setSize(apk.length());
        // From the second update on, Android may skip its own confirmation screen.
        if(Build.VERSION.SDK_INT>=31)params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        int id=installer.createSession(params);
        try(PackageInstaller.Session s=installer.openSession(id)){
            try(InputStream in=new FileInputStream(apk);OutputStream out=s.openWrite("NovelReader.apk",0,apk.length())){
                byte[] buffer=new byte[65536];int n;
                while((n=in.read(buffer))!=-1)out.write(buffer,0,n);
                s.fsync(out);
            }
            int flags=PendingIntent.FLAG_UPDATE_CURRENT|(Build.VERSION.SDK_INT>=31?PendingIntent.FLAG_MUTABLE:0);
            s.commit(PendingIntent.getBroadcast(app,id,new Intent(app,Answer.class).setAction(DONE),flags).getIntentSender());
        }catch(IOException|RuntimeException e){installer.abandonSession(id);throw e;}
    }
    /** Receives the installer answer. Not exported, so other apps cannot forge it. */
    public static final class Answer extends BroadcastReceiver {
        @Override public void onReceive(Context c,Intent i){
            if(!DONE.equals(i.getAction()))return;
            int status=i.getIntExtra(PackageInstaller.EXTRA_STATUS,PackageInstaller.STATUS_FAILURE);
            String message;
            if(status==PackageInstaller.STATUS_PENDING_USER_ACTION){
                Intent confirm=i.getParcelableExtra(Intent.EXTRA_INTENT);
                if(confirm!=null)c.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return;
            }
            if(status==PackageInstaller.STATUS_SUCCESS)message="Novel Reader atualizado";
            else if(status==PackageInstaller.STATUS_FAILURE_ABORTED)message="Atualização cancelada";
            else if(status==PackageInstaller.STATUS_FAILURE_CONFLICT||status==PackageInstaller.STATUS_FAILURE_INCOMPATIBLE)message="Assinatura diferente. Não desinstale o app.";
            else message="Não foi possível atualizar";
            android.widget.Toast.makeText(c,message,android.widget.Toast.LENGTH_LONG).show();
        }
    }
}
