package br.com.novelreader.teste;
import java.util.*;

/** Blocks requests to well known advertising networks. Matches the domain and all of its subdomains. */
final class AdBlock {
    private final Set<String> domains=new HashSet<>();
    AdBlock(String list){
        for(String line:list.split("\\r?\\n")){
            String d=line.trim().toLowerCase(Locale.ROOT);
            if(!d.isEmpty()&&!d.startsWith("#"))domains.add(d);
        }
    }
    boolean blocks(String host){
        if(host==null)return false;
        String h=host.toLowerCase(Locale.ROOT);
        while(true){
            if(domains.contains(h))return true;
            int dot=h.indexOf('.');
            if(dot<0)return false;
            h=h.substring(dot+1);
        }
    }
    /** Approximate registrable domain, enough to compare a chapter site with the target of a link. */
    static String site(String host){
        if(host==null)return "";
        String[] p=host.toLowerCase(Locale.ROOT).split("\\.");
        if(p.length<=2)return String.join(".",p);
        boolean compound=p[p.length-1].length()==2&&p[p.length-2].length()<=3;
        int keep=compound?3:2;
        return String.join(".",Arrays.copyOfRange(p,p.length-keep,p.length));
    }
}
