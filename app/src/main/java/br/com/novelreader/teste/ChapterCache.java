package br.com.novelreader.teste;
import java.io.*;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class ChapterCache {
    private static File path(File dir,String source)throws Exception{
        byte[] digest=MessageDigest.getInstance("SHA-256").digest(source.getBytes(StandardCharsets.UTF_8));
        StringBuilder name=new StringBuilder("nr-gem-");
        for(byte b:digest)name.append(Integer.toHexString(256+(b&255)).substring(1));
        return new File(dir,name.toString());
    }
    static synchronized String read(File dir,String source){
        try{
            File f=path(dir,source);
            if(!f.isFile()||f.length()>640000)return null;
            try(DataInputStream in=new DataInputStream(new BufferedInputStream(new FileInputStream(f)))){
                byte[] bytes=new byte[(int)f.length()];in.readFully(bytes);
                String value=new String(bytes,StandardCharsets.UTF_8);
                if(value.length()>160000||value.trim().isEmpty())return null;
                f.setLastModified(System.currentTimeMillis());return value;
            }
        }catch(Exception e){return null;}
    }
    /** The saved chapters were translated with the old terms. */
    static synchronized void clear(File dir){
        File[] files=dir.listFiles(f->f.getName().startsWith("nr-gem-"));
        if(files!=null)for(File f:files)f.delete();
    }
    static synchronized void save(File dir,String source,String value){
        try{
            File temp=File.createTempFile("pending-nr-",null,dir);
            try{
                try(OutputStream out=new FileOutputStream(temp)){out.write(value.getBytes(StandardCharsets.UTF_8));}
                if(!temp.renameTo(path(dir,source)))return;
            }finally{temp.delete();}
            File[] files=dir.listFiles(f->f.getName().startsWith("nr-gem-"));
            if(files==null)return;
            Arrays.sort(files,Comparator.comparingLong(File::lastModified));
            for(int i=0;i<files.length-12;i++)files[i].delete();
        }catch(Exception ignored){}
    }
}
