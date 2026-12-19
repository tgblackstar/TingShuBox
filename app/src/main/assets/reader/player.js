// Executed only for the selected chapter. Return playback state, never the media URL.
(command) => {
  if (self !== top || (location.href !== command.test &&
      (location.protocol !== "https:" || location.port ||
       !["m.ting55.com","ting55.com","www.ting55.com"].includes(location.hostname)))) return null;
  const seq=command.seq;
  if (location.pathname.replace(/\/$/,"") !== command.path) return {seq,state:"moved"};
  if (document.querySelector('#challenge-form,iframe[src*=captcha]') ||
      /人机验证|安全验证|请完成验证|verify you are human|just a moment/i.test(document.title))
    return {seq,state:"challenge"};
  const all=document.querySelectorAll("audio");
  const a=document.querySelector("audio#player") || (all.length===1 ? all[0] : null);
  const key=Symbol.for("tingshubox.player.51");
  let p=window[key];
  if(p?.ended)return {seq,state:"end"};
  if(!a)return {seq,state:"loading"};
  if(!p || p.audio!==a){
    p?.audio?.pause();
    p=window[key]={audio:a,seek:-1,started:false};
    a.addEventListener("ended",e=>{
      if(window[key]===p){p.ended=true;e.stopImmediatePropagation();}
    },true);
  }
  function report(state){
    return {seq,state,pos:Math.round(a.currentTime*1000)||0,
      duration:Number.isFinite(a.duration)?Math.round(a.duration*1000):0,
      ready:a.readyState,network:a.networkState,error:a.error?.code||0,
      seek:p.seek,waiting:p.seek!==command.seekId||a.seeking,rate:a.playbackRate};
  }
  if(command.paused){a.pause();p.started=false;p.denied=false;}
  if(a.error){
    if(!p.failedAt)p.failedAt=Date.now();
    return report(Date.now()-p.failedAt>4000?"error":"waiting");
  }
  p.failedAt=0;
  try{
    if(a.playbackRate!==command.rate)a.playbackRate=command.rate;
    if(a.volume!==command.volume)a.volume=command.volume;
    if(p.seek!==command.seekId && a.readyState>=1){
      if(command.seek>0||p.seek>=0)a.currentTime=command.seek/1000;
      p.seek=command.seekId;
    }
  }catch(_){}
  if(command.paused)return report("paused");
  if(a.ended)return report("end");
  if(a.paused&&p.started)return report("interrupted");
  if(p.denied)return report("denied");
  if(a.paused&&!p.pending&&(a.currentSrc||a.getAttribute("src")||a.querySelector("source[src]")||a.srcObject)){
    p.pending=true;
    a.play().catch(e=>{p.denied=e.name==="NotAllowedError";}).finally(()=>{p.pending=false;});
  }
  if(!a.paused&&a.readyState>=2)p.started=true;
  return report(a.paused||a.readyState<2||a.seeking?"waiting":"playing");
}
