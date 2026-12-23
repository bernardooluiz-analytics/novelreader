package br.com.novelreader.teste;
import java.util.*;
import java.util.regex.*;

final class Words {
    static final int[] RATES={8,9,10,11,12,13,14,15,16,17,18,19,20};
    static int direction(int top,int bottom,int y,int height){
        return top<y?-1:bottom>y+height?1:0;
    }
    static final int DEFAULT=13;
    static String label(int rate){return rate/10+(rate%10==0?"":","+rate%10)+"×";}
    static int minutes(String text,int rate){
        return Math.max(1,Math.round(text.trim().split("\\s+").length*10f/(155*rate)));
    }
    private static final Pattern WORD=Pattern.compile("[\\p{L}\\p{N}\\p{M}]+(?:[-’'][\\p{L}\\p{N}\\p{M}]+)*");
    final int[] starts,ends;
    Words(String text){
        Matcher match=WORD.matcher(text);
        int[] a=new int[128],b=new int[128];int count=0;
        while(match.find()){
            if(count==a.length){a=Arrays.copyOf(a,count*2);b=Arrays.copyOf(b,count*2);}
            a[count]=match.start();b[count++]=match.end();
        }
        starts=Arrays.copyOf(a,count);ends=Arrays.copyOf(b,count);
    }
    int at(int offset){
        if(starts.length==0)return -1;
        int k=Arrays.binarySearch(starts,offset);
        return k>=0?k:Math.max(0,-k-2);
    }
    int first(int offset){
        int k=at(offset);
        if(k<0)return 0;
        if(offset>=ends[k]&&k+1<starts.length)k++;
        return starts[k];
    }
    // The clock is expressed in media time, even when playback is accelerated.
    static final class Clock {
        final int[] when,where;
        final int count;
        Clock(String text,List<int[]> events,int hz,int duration){
            Words w=new Words(text);
            count=w.starts.length;
            where=w.starts;when=new int[count+1];
            when[count]=Math.max(1,duration);
            if(count==0)return;
            int[] weight=new int[count+1];
            for(int k=0;k<count;k++){
                int gap=(k+1<count?where[k+1]:text.length())-w.ends[k];
                weight[k+1]=weight[k]+3+Math.min(16,w.ends[k]-where[k])+Math.min(6,Math.max(0,gap-1)*3);
            }
            int previous=0;
            if(hz>0)for(int[] e:events){
                if(e[0]<0||e[1]<0||e[1]>=text.length())continue;
                int k=w.at(e[1]);
                long t=1000L*e[0]/hz;
                if(k<=previous||t<=when[previous]||t>=duration)continue;
                // Reject corrupt markers that jump over paragraphs in a few milliseconds.
                if(t-when[previous]<35L*(k-previous)||duration-t<20L*(count-k))continue;
                if(Math.abs((double)t/duration-(double)weight[k]/weight[count])>0.25)continue;
                when[k]=(int)t;
                fill(previous,k,weight);previous=k;
            }
            fill(previous,count,weight);
        }
        private void fill(int from,int to,int[] weight){
            for(int i=from+1;i<to;i++)when[i]=when[from]+(int)((long)(weight[i]-weight[from])*
                (when[to]-when[from])/(weight[to]-weight[from]));
        }
        int offset(int ms){
            if(count==0||ms<=0)return 0;
            int k=Arrays.binarySearch(when,ms);
            return where[Math.min(count-1,k>=0?k:-k-2)];
        }
    }
}
