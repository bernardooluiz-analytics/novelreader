package br.com.novelreader.teste;
import java.util.*;

/** Splits a chapter into narration blocks that always end at a sentence, so the voice never stops mid-phrase. */
final class SpeechBlocks {
    static final int MIN=110, FIRST=220, SECOND=350, LIMIT=600;
    final List<String> texts=new ArrayList<>();
    final List<Integer> starts=new ArrayList<>();
    SpeechBlocks(String source,int begin,boolean pt){
        String text=source.substring(begin);
        int[] marks=Narration.sentences(text,pt);
        int from=0;
        for(int i=0;i+1<marks.length;i++){
            // Small blocks first, so the voice starts fast and the next block has time to get ready.
            int end=marks[i+1],limit=texts.isEmpty()?FIRST:texts.size()==1?SECOND:LIMIT;
            boolean last=i+2>=marks.length;
            if(!last&&(marks[i+2]-from<=limit||end-from<MIN))continue;
            add(text,from,end,begin);from=end;
        }
    }
    private void add(String text,int from,int end,int base){
        while(from<end&&Character.isWhitespace(text.charAt(from)))from++;
        while(end>from&&Character.isWhitespace(text.charAt(end-1)))end--;
        if(from>=end)return;
        // A single gigantic sentence still has to respect the engine limit.
        int cursor=from;
        for(String part:TextChunks.split(text.substring(from,end),LIMIT*2)){
            int at=text.indexOf(part,cursor);
            if(at<0)at=cursor;
            texts.add(part);starts.add(base+at);cursor=at+part.length();
        }
    }
    int size(){return texts.size();}
    boolean isEmpty(){return texts.isEmpty();}
}
