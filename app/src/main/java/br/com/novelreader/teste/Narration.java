package br.com.novelreader.teste;
import java.util.*;
import java.util.regex.*;
import java.text.BreakIterator;

final class Narration {
    static final String DEFAULT="Kyle=Caio";
    final String audio;
    final int[] offsets;
    Narration(String text,String rules){
        Map<String,String> names=new LinkedHashMap<>();
        StringBuilder pattern=new StringBuilder();
        for(String line:rules.split("\n")){
            if(line.trim().isEmpty())continue;
            String[] pair=line.split("=",2);
            String key=pair[0].trim().toLowerCase(Locale.ROOT);
            if(pair.length!=2||key.isEmpty()||pair[1].trim().isEmpty()||key.length()>64||pair[1].length()>64||names.size()>=80)
                throw new IllegalArgumentException("Até 80 linhas no formato Kyle=Caio");
            if(pattern.length()>0)pattern.append('|');
            pattern.append(Pattern.quote(key));
            names.put(key,pair[1].trim());
        }
        Matcher m=Pattern.compile("(?iu)(?<![\\p{L}\\p{N}_])(?:"+pattern+")(?![\\p{L}\\p{N}_])").matcher(text);
        StringBuilder out=new StringBuilder();
        List<Integer> map=new ArrayList<>();
        int pos=0;
        while(!names.isEmpty()&&m.find()){
            while(pos<m.start()){map.add(pos);out.append(text.charAt(pos++));}
            String value=names.get(m.group().toLowerCase(Locale.ROOT));
            if(value==null)value=m.group();
            for(int i=0;i<value.length();i++)map.add(pos+i*(m.end()-pos)/value.length());
            out.append(value);pos=m.end();
        }
        while(pos<text.length()){map.add(pos);out.append(text.charAt(pos++));}
        audio=out.toString();offsets=new int[map.size()+1];
        for(int i=0;i<map.size();i++)offsets[i]=map.get(i);
        offsets[map.size()]=text.length();
    }
    static int[] sentences(String text,boolean pt){
        BreakIterator iterator=BreakIterator.getSentenceInstance(pt?new Locale("pt","BR"):Locale.US);
        List<Integer> list=new ArrayList<>();
        int base=0;
        for(String p:text.split("\n\n")){
            iterator.setText(p);
            for(int i=iterator.first();i!=BreakIterator.DONE&&i<p.length();i=iterator.next())list.add(base+i);
            base+=p.length()+2;
        }
        list.add(text.length());
        int[] result=new int[list.size()];
        for(int i=0;i<result.length;i++)result[i]=list.get(i);
        return result;
    }
}
