package br.com.novelreader.teste;
import java.util.*;

/** Sentence ranges of the visible page, without the surrounding blank space. */
final class Sentences {
    final int[] starts,ends;
    Sentences(String text,boolean pt){
        int[] marks=text.isEmpty()?new int[]{0}:Narration.sentences(text,pt);
        int[] a=new int[marks.length],b=new int[marks.length];
        int count=0;
        for(int i=0;i+1<marks.length;i++){
            int from=marks[i],to=marks[i+1];
            while(from<to&&Character.isWhitespace(text.charAt(from)))from++;
            while(to>from&&Character.isWhitespace(text.charAt(to-1)))to--;
            if(from<to){a[count]=from;b[count++]=to;}
        }
        starts=Arrays.copyOf(a,count);ends=Arrays.copyOf(b,count);
    }
    int at(int offset){
        if(starts.length==0)return -1;
        int k=Arrays.binarySearch(starts,offset);
        return k>=0?k:Math.max(0,-k-2);
    }
}
