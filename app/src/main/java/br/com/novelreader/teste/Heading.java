package br.com.novelreader.teste;
import java.util.regex.*;

final class Heading {
    private static final Pattern NUMBER=Pattern.compile("(?iu)\\b(?:chapter|ch\\.?|cap[ií]tulo|cap\\.?)\\s*[:#-]?\\s*(\\d+)\\b");
    static String format(String name,String number,boolean pt){
        name=name.replaceAll("\\s+"," ").trim();
        Matcher m=NUMBER.matcher(name);
        if(m.find()){
            if(number.isEmpty())number=m.group(1);
            name=name.substring(m.end()).trim();
        }
        if(!number.matches("[0-9]+"))return name;
        name=name.replaceFirst("^"+number+"\\b","").replaceFirst("\\b"+number+"$","")
            .replaceAll("^[\\s:·|–—.\\-]+|[\\s:·|–—\\-]+$","");
        return (pt?"Capítulo ":"Chapter ")+number+(name.isEmpty()?"":". "+name);
    }
    /** Sites often put only the number or the story name in the heading and leave the chapter title in the first line of the text. */
    static String complete(String title,String number,String story,String text){
        String plain="Chapter "+number;
        if(number.isEmpty()||!title.startsWith(plain))return title;
        String name=letters(title.substring(plain.length()));
        if(!name.isEmpty()&&!name.equals(letters(story)))return title;
        int end=text.indexOf("\n\n");
        String first=end<0?"":text.substring(0,end).trim();
        Matcher m=NUMBER.matcher(first);
        if(first.length()<=200&&m.find()&&m.start()==0&&m.group(1).equals(number)){
            String found=format(first,number,false);
            if(!letters(found.substring(plain.length())).equals(letters(story)))return found;
        }
        return plain;
    }
    private static String letters(String s){return s.replaceAll("[^\\p{L}\\p{N}]+","").toLowerCase(java.util.Locale.ROOT);}
    static String stripRepeated(String source,String title){
        int end=source.indexOf("\n\n");
        if(end<0)return source;
        String first=source.substring(0,end);
        if(first.length()>200)return source;
        String candidate=format(first,"",false);
        if(candidate.equalsIgnoreCase(title)||NUMBER.matcher(first).find()&&title.startsWith(candidate+". "))
            return source.substring(end+2);
        return source;
    }
}
