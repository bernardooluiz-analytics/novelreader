package br.com.novelreader.teste;

import static org.junit.Assert.*;
import org.junit.Test;

public class ReaderTest {
    private static String chapter(){
        StringBuilder s=new StringBuilder("Capítulo 184. O martelo");
        for(int i=0;i<60;i++){
            s.append("\n\n");
            for(int k=0;k<=i%5;k++)s.append("Kyle abriu a porta número ").append(i).append(" e olhou para a noite fria. ");
        }
        return s.toString().replace(" \n","\n").trim();
    }
    @Test public void blocosTerminamEmFraseENadaSePerde(){
        String text=chapter();
        SpeechBlocks b=new SpeechBlocks(text,0,true);
        assertTrue(b.texts.get(0).length()<=SpeechBlocks.FIRST);
        assertTrue("título não pode ficar sozinho",b.texts.get(0).length()>=SpeechBlocks.MIN);
        StringBuilder all=new StringBuilder();
        for(int i=0;i<b.size();i++){
            String t=b.texts.get(i);int at=b.starts.get(i);
            assertEquals(t,text.substring(at,at+t.length()));
            assertTrue(t.length()<=SpeechBlocks.LIMIT);
            if(i>0)assertTrue(t,t.endsWith("."));
            all.append(t);
        }
        assertEquals(text.replaceAll("\\s",""),all.toString().replaceAll("\\s",""));
    }
    @Test public void blocoPodeComecarNoMeio(){
        String text=chapter();int begin=text.indexOf("noite",900);
        SpeechBlocks b=new SpeechBlocks(text,begin,true);
        assertEquals(begin,(int)b.starts.get(0));
        assertTrue(b.texts.get(0).startsWith("noite"));
    }
    @Test public void fraseGiganteRespeitaLimite(){
        SpeechBlocks b=new SpeechBlocks("palavra ".repeat(800),0,true);
        for(String t:b.texts)assertTrue(t.length()<=SpeechBlocks.LIMIT*2);
        assertEquals(800,String.join(" ",b.texts).split(" ").length);
    }
    @Test public void textoVazio(){
        assertTrue(new SpeechBlocks("",0,true).isEmpty());
        assertEquals(-1,new Sentences("",true).at(0));
    }
    @Test public void destaqueCobreAFraseInteira(){
        String t="Primeira frase. Segunda frase aqui!\n\nOutro parágrafo.";
        Sentences s=new Sentences(t,true);
        int k=s.at(t.indexOf("aqui"));
        assertEquals("Segunda frase aqui!",t.substring(s.starts[k],s.ends[k]));
        k=s.at(t.indexOf("parágrafo"));
        assertEquals("Outro parágrafo.",t.substring(s.starts[k],s.ends[k]));
    }
    @Test public void bloqueioDeAnuncios(){
        AdBlock a=new AdBlock("# x\ndoubleclick.net\r\nadnxs.com");
        assertTrue(a.blocks("securepubads.g.doubleclick.net"));
        assertTrue(a.blocks("DoubleClick.net"));
        assertFalse(a.blocks("notdoubleclick.net"));
        assertFalse(a.blocks("www.empirenovel.com"));
        assertFalse(a.blocks(null));
        assertEquals("empirenovel.com",AdBlock.site("www.empirenovel.com"));
        assertEquals("exemplo.com.br",AdBlock.site("www.exemplo.com.br"));
    }
    @Test public void numeroDaVersao(){
        assertEquals(12,Updater.build(Updater.REPO+"/releases/tag/build-12"));
        assertEquals(0,Updater.build(Updater.REPO+"/releases"));
        assertEquals(0,Updater.build(null));
    }
    @Test public void lugarSobreviveATrocaDeIdioma(){
        String en="Chapter 1\n\nShort one.\n\nFirst half here. Second half here.";
        String pt="Capítulo 1\n\nUm parágrafo bem mais comprido.\n\nA primeira metade aqui. A segunda metade aqui.";
        Reading.Place p=Reading.Place.of(en,en.indexOf("Second"));
        assertEquals(2,p.paragraph);
        Sentences s=new Sentences(pt,true);
        assertTrue(pt.substring(s.starts[s.at(p.in(pt)+2)]).startsWith("A segunda"));
        assertEquals(en.indexOf("Second"),p.in(en));
        assertEquals(pt.indexOf("Um"),Reading.Place.of(en,en.indexOf("Short")).in(pt));
        assertTrue(new Reading.Place(9,1).in(pt)<pt.length());
        assertEquals(0,new Reading.Place(0,0).in(""));
    }
    @Test public void tituloDoCapituloVemDoTextoQuandoFalta(){
        String story="Strongest Hammer God",text="Chapter 184: The Old Forge\n\nHe lifted the hammer.";
        String full="Chapter 184. The Old Forge";
        for(String site:new String[]{"Chapter 184","Strongest Hammer God - Chapter 184","Strongest Hammer God 184"}){
            String title=Heading.complete(Heading.format(site,"184",false),"184",story,text);
            assertEquals(full,title);
            assertEquals("He lifted the hammer.",Heading.stripRepeated(text,title));
        }
        assertEquals("Chapter 184. Real Title",Heading.complete("Chapter 184. Real Title","184",story,text));
        assertEquals("Chapter 184",Heading.complete("Chapter 184","184",story,"He said Chapter 184 was over.\n\nMore."));
        assertEquals("Chapter 184",Heading.complete("Chapter 184. "+story,"184",story,"No title here.\n\nMore."));
        assertEquals("Prologue",Heading.complete("Prologue","",story,text));
    }
}
