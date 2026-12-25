package br.com.novelreader.teste;
import java.util.*;
final class Reading {
    static String normalize(String text){
        StringBuilder out=new StringBuilder();
        for(String line:text.split("[\\r\\n\\u2028\\u2029]+")){
            String p=line.trim();
            if(!p.isEmpty()){
                if(out.length()>0)out.append("\n\n");
                out.append(p);
            }
        }
        return out.toString();
    }
    static final class Parts{
        final List<String> input=new ArrayList<>();
        final List<String> before=new ArrayList<>();
        final StringBuilder result=new StringBuilder();
        Parts(String text){
            for(String paragraph:normalize(text).split("\n\n")){
                boolean first=true;
                for(String part:TextChunks.split(paragraph,1500)){
                    before.add(input.isEmpty()?"":first?"\n\n":" ");
                    input.add(part);first=false;
                }
            }
        }
        void add(int i,String value){
            result.append(before.get(i)).append(value.replaceAll("[\\r\\n\\u2028\\u2029]+"," ").trim());
        }
    }
    static String visible(boolean pt,String original,String translated){return pt?translated:original;}
    static int minutes(String text){return Math.max(1,Math.round(text.trim().split("\\s+").length/155f));}
    static int para(String text,int offset){
        int n=0;
        for(int i=0;(i=text.indexOf("\n\n",i))>=0&&i+2<=offset;i+=2)n++;
        return n;
    }
    static int start(String text,int number){
        int pos=0;
        for(int i=0;i<number;i++){
            int k=text.indexOf("\n\n",pos);
            if(k<0)break;
            pos=k+2;
        }
        return pos;
    }
    /** A place in the chapter that survives the change of language: the paragraph and how far into it. */
    static final class Place{
        final int paragraph;final float within;
        Place(int paragraph,float within){this.paragraph=paragraph;this.within=within;}
        static Place of(String text,int offset){
            int number=para(text,offset),from=start(text,number),length=end(text,from)-from;
            return new Place(number,length<=0?0:Math.max(0,Math.min(1,(offset-from)/(float)length)));
        }
        int in(String text){
            int from=start(text,paragraph),length=end(text,from)-from;
            return from+Math.min(Math.max(0,length-1),Math.round(within*length));
        }
        private static int end(String text,int from){
            int k=text.indexOf("\n\n",from);
            return k<0?text.length():k;
        }
    }
    static boolean matches(String current,String candidate,boolean pt,boolean desired,String text,String target){
        return current.equals(candidate)&&pt==desired&&!target.isEmpty()&&text.equals(target);
    }
}
