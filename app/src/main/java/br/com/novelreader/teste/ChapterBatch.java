package br.com.novelreader.teste;
import java.util.*;

final class ChapterBatch {
    static final int LIMIT=11000;
    final List<String> lines=new ArrayList<>();
    final List<String> joins=new ArrayList<>();
    int size;
    static List<ChapterBatch> split(String source){
        List<ChapterBatch> result=new ArrayList<>();
        ChapterBatch batch=new ChapterBatch();
        for(String p:Reading.normalize(source).split("\n\n")){
            boolean first=true;
            for(String part:TextChunks.split(p,LIMIT)){
                if(!batch.lines.isEmpty()&&(batch.size+part.length()>LIMIT||batch.lines.size()>=140)){
                    result.add(batch);batch=new ChapterBatch();
                }
                batch.joins.add(result.isEmpty()&&batch.lines.isEmpty()?"":first?"\n\n":" ");
                batch.lines.add(part);batch.size+=part.length();first=false;
            }
        }
        if(!batch.lines.isEmpty())result.add(batch);
        return result;
    }
    String assemble(List<String> output){
        if(output.size()!=lines.size())throw new IllegalArgumentException();
        StringBuilder text=new StringBuilder();
        for(int i=0;i<lines.size();i++){
            String value=output.get(i).replaceAll("[\\r\\n\\u2028\\u2029]+"," ").trim();
            if(value.isEmpty()||value.length()>lines.get(i).length()*5+160||
              (lines.get(i).length()>180&&value.length()*3<lines.get(i).length()))throw new IllegalArgumentException();
            text.append(joins.get(i)).append(value);
        }
        return text.toString();
    }
}
