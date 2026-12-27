package br.com.novelreader.teste;
import java.util.*;
import java.util.regex.*;

/** The glossary: one "english=português" per line. A note in parentheses tells the AI when the term applies. */
final class Terms {
    static final String DEFAULT=String.join("\n",
        "initial (nível de poder)=inicial","early (nível de poder)=começo","mid (nível de poder)=médio","late (nível de poder)=avançado","peak (nível de poder)=pico",
        "pebble=pedrinha","stone=pedra","wyrm=wyrm");
    static final int LIMIT=600,SENT=120;
    static LinkedHashMap<String,String> parse(String text){
        LinkedHashMap<String,String> result=new LinkedHashMap<>();
        for(String line:text.split("\n")){
            if(line.trim().isEmpty())continue;
            String[] pair=line.split("=",2);
            String key=pair[0].trim().replaceAll("\\s+"," ").toLowerCase(Locale.ROOT);
            if(pair.length!=2||word(key).isEmpty()||pair[1].trim().isEmpty()||key.length()>90||pair[1].trim().length()>60)
                throw new IllegalArgumentException("Confira a linha: "+line.trim());
            result.put(key,pair[1].trim());
        }
        if(result.size()>LIMIT)throw new IllegalArgumentException("Use até "+LIMIT+" termos");
        return result;
    }
    static String join(Map<String,String> terms){
        StringBuilder text=new StringBuilder();
        terms.forEach((key,value)->text.append(text.length()>0?"\n":"").append(key).append('=').append(value));
        return text.toString();
    }
    static String word(String key){return key.replaceAll("\\s*\\([^)]*\\)?","").trim();}
    private static Pattern pattern(String key){
        return Pattern.compile("(?iu)(?<![\\p{L}\\p{N}])"+Pattern.quote(word(key)).replace(" ","\\E[\\s-]+\\Q")+"(s?)(?![\\p{L}\\p{N}])");
    }
    /** Only what appears in the passage is sent. The reader's own terms win over the learned ones. */
    static LinkedHashMap<String,String> relevant(String text,Map<String,String> fixed,Map<String,String> learned){
        LinkedHashMap<String,String> result=new LinkedHashMap<>();
        Set<String> own=new HashSet<>();
        for(String key:fixed.keySet())own.add(word(key));
        for(Map<String,String> source:Arrays.asList(fixed,learned))for(Map.Entry<String,String> e:source.entrySet()){
            if(result.size()>=SENT)return result;
            if(source==learned&&own.contains(word(e.getKey())))continue;
            if(pattern(e.getKey()).matcher(text).find())result.put(e.getKey(),e.getValue());
        }
        return result;
    }
    /** Keeps a term chosen by the AI, unless it is odd or would make two different words look the same. */
    static boolean learn(Map<String,String> learned,Map<String,String> fixed,String english,String portuguese,String source){
        String key=english.trim().replaceAll("\\s+"," ").toLowerCase(Locale.ROOT),value=portuguese.trim();
        if(key.length()<3||key.length()>60||value.isEmpty()||value.length()>60||learned.size()>=LIMIT||learned.containsKey(key))return false;
        if((key+value).matches("(?s).*[=()\\r\\n\\u2028\\u2029].*")||!pattern(key).matcher(source).find())return false;
        for(Map<String,String> known:Arrays.asList(fixed,learned))for(Map.Entry<String,String> e:known.entrySet())
            if(same(word(e.getKey()),key)||e.getValue().equalsIgnoreCase(value))return false;
        learned.put(key,value);return true;
    }
    /** Another English term that already uses this Portuguese word, or null when the choice is free. */
    static String clash(Map<String,String> fixed,Map<String,String> learned,String english,String portuguese){
        String key=english.trim().toLowerCase(Locale.ROOT),found=null;
        for(Map<String,String> known:Arrays.asList(fixed,learned))for(Map.Entry<String,String> e:known.entrySet()){
            if(same(word(e.getKey()),key))return null;
            if(found==null&&e.getValue().equalsIgnoreCase(portuguese.trim()))found=word(e.getKey());
        }
        return found;
    }
    /** "Grand Masters", "grand-master" and "grandmaster" are one term. */
    private static boolean same(String a,String b){return plain(a).equals(plain(b));}
    private static String plain(String s){return s.replaceAll("[\\s-]+","").replaceAll("s$","");}
}
