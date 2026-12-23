package br.com.novelreader.teste;
import java.util.*;
final class TextChunks {
    static List<String> split(String source,int limit){
        if(limit<50)throw new IllegalArgumentException("limit");
        List<String> result=new ArrayList<>();String s=source==null?"":source.trim();int pos=0;
        while(pos<s.length()){
            int end=Math.min(s.length(),pos+limit);
            if(end<s.length()){
                int lower=pos+limit/2;int b=s.lastIndexOf("\n\n",end-2);
                if(b<lower){b=-1;for(int i=end-1;i>=lower;i--)if(Character.isWhitespace(s.charAt(i))){b=i;break;}}
                if(b>=lower)end=b;
                if(end<s.length()&&end>pos&&Character.isHighSurrogate(s.charAt(end-1))&&Character.isLowSurrogate(s.charAt(end)))end--;
            }
            String part=s.substring(pos,end).trim();if(!part.isEmpty())result.add(part);pos=end;
            while(pos<s.length()&&Character.isWhitespace(s.charAt(pos)))pos++;
        }
        return result;
    }
}
