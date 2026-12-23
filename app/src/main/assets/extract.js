(function() {
  const title=document.title||"";
  const body=document.body;
  if(!body) return JSON.stringify({state:"wait"});
  if (/just a moment|checking your browser|attention required/i.test(title)||document.querySelector("#challenge-running,#challenge-stage")) return JSON.stringify({state:"verify"});
  const unwanted="nav,header,footer,aside,script,style,button,form,iframe,ins,figure,[role='navigation'],[role='banner'],[class*='advert'],[id*='advert'],[class~='ads'],[class~='ad'],[id^='ad-'],[class*='comment'],[id*='comment'],[class*='pagination']";
  function visible(el) {
    if (el.closest(unwanted)) return false;
    const s=getComputedStyle(el);
    return !!el.getClientRects().length && s.display!=="none" && s.visibility!=="hidden";
  }
  function clean(s) {return String(s||"").replace(/\u00a0/g," ").replace(/\r/g,"").replace(/[ \t]+/g," ").trim();}
  function paragraphs(el) {
    const p=Array.from(el.querySelectorAll("p")).filter(visible).map(n=>clean(n.innerText)).filter(t=>t.length>1);
    if(p.join(" ").length>=450 && p.length>=3)return p;
    return clean(el.innerText).split(/\n+/).map(clean).filter(t=>t.length>1 && !/^(previous|next)( chapter)?$|^report chapter$|^advertisement$|^chapter list$/i.test(t));
  }
  function score(el) {
    if(!visible(el))return null;
    const ps=paragraphs(el); const total=ps.reduce((s,t)=>s+t.length,0);
    if(total<500 || ps.length<3 || total>250000)return null;
    const links=Array.from(el.querySelectorAll("a")).filter(visible).reduce((s,a)=>s+clean(a.innerText).length,0);
    if(links>total*.18)return null;
    const prose=ps.filter(t=>t.length>=30).reduce((s,t)=>s+t.length,0);
    const ratio=prose/total;
    if(ratio<.65)return null;
    const id=(el.id||"")+" "+(typeof el.className==="string"?el.className:"");
    const specificity=/chapter|cha-content|reading-content|novel-content|text-content|chaptertext|reader-content/i.test(id)?1.4:(el.tagName==="ARTICLE"?1.12:1);
    return {ps, value:Math.min(prose,50000)*specificity/(1+links/Math.max(1,total)*4)};
  }
  const selectors=["#chapter-content","#chapter_content","#chapterText","#chapter-body","#cha-content",".chapter-content",".chapter-body",".chapter-text",".reading-content",".novel-content","article","main","[role='main']","[class*='chapter-content']","[id*='chapter-content']"];
  let candidates=Array.from(new Set(selectors.flatMap(sel=>Array.from(document.querySelectorAll(sel)))));
  
  let best=null;
  for(const el of candidates){const r=score(el);if(r&&(!best||r.value>best.value))best=r;}
  if(!best) {
    for(const el of Array.from(document.querySelectorAll("div,section")).filter(el=>el.querySelectorAll("p").length>=5).slice(0,500)) {
      const r=score(el);if(r&&(!best||r.value>best.value))best=r;
    }
  }
  if(!best)return JSON.stringify({state:"missing"});
  const heading=Array.from(document.querySelectorAll("h1,h2,.chapter-title")).filter(visible).find(el=>/chapter\s*\d|ch\.\s*\d/i.test(el.innerText))||document.querySelector("h1,.chapter-title");
  function link(direction){
    const r=direction===1?"next":"prev";
    const a=Array.from(document.querySelectorAll("a[href]")).find(n=>{
      if(!visible(n))return false;
      try{const u=new URL(n.href);if(u.origin!==location.origin||u.pathname===location.pathname)return false;
        const before=location.pathname.replace(/\/$/,"").split("/").slice(0,-1).join("/");
        if(!u.pathname.startsWith(before+"/"))return false;
        const label=[n.rel,n.getAttribute("aria-label"),n.title,n.innerText,n.className].join(" ");
        return direction===1?/\bnext\b/i.test(label):/\b(prev|previous)\b/i.test(label);
      }catch(e){return false;}
    });
    return a?a.href:"";
  }
  const text=best.ps.join("\n\n").trim();
  if(text.length>160000)return JSON.stringify({state:"too_long"});
  return JSON.stringify({state:"ok",url:location.href,title:clean(heading?heading.innerText:title).slice(0,180),text:text,next:link(1),prev:link(-1)});
})();
