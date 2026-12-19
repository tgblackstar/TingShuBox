// Runs in an isolated extension scope. Audio URLs and credentials never cross this port.
(() => {
  if (self !== top || !/^\/book\/\d+-\d+\/?$/.test(location.pathname)) return;
  const path = location.pathname.replace(/\/$/, "");
  const port = browser.runtime.connectNative("reader");
  let command, audio, inFlight = false, ended = false, timer, denied = false;
  let pendingSeek = -1, requested = -1, failedAt = 0, previouslyPlaying = false;
  function report(state) {
    const a = audio;
    port.postMessage({
      state, seq: command.seq, pos: Math.round((a?.currentTime || 0)*1000),
      duration: Number.isFinite(a?.duration) ? Math.round(a.duration*1000) : 0,
      ready: a?.readyState || 0, network:a?.networkState || 0, error:a?.error?.code || 0,
      rate:a?.playbackRate || 1, seek:requested, waiting:pendingSeek>=0
    });
  }
  function tick() {
    if (!command) return;
    if (location.pathname.replace(/\/$/,"") !== path || command.path !== path) {
      audio?.pause();report("moved");return;
    }
    if (document.querySelector('#challenge-form,iframe[src*=captcha]') ||
        /人机验证|安全验证|请完成验证|verify you are human|just a moment/i.test(document.title)) {
      audio?.pause();report("challenge");return;
    }
    if (ended) { report("end");return; }
    const all = document.querySelectorAll("audio");
    const next = document.querySelector("audio#player") || (all.length === 1 ? all[0] : null);
    if (next && next !== audio) {
      audio?.pause(); audio=next; previouslyPlaying=false; failedAt=0; denied=false;
    }
    if (!audio) { report("loading");return; }
    if (command.paused) audio.pause();
    if (audio.error) {
      if (!failedAt) failedAt=Date.now();
      report(Date.now()-failedAt > 4000 ? "error" : "waiting");return;
    }
    failedAt=0;
    try {
      if (audio.playbackRate !== command.rate) audio.playbackRate=command.rate;
      if (audio.volume !== command.volume) audio.volume=command.volume;
      if (pendingSeek >= 0 && audio.readyState >= 1) {
        audio.currentTime=pendingSeek/1000; pendingSeek=-1;
      }
    } catch (_) {}
    if (command.paused) { previouslyPlaying=false;report("paused");return; }
    if (audio.ended) { ended=true;report("end");return; }
    if (audio.paused && previouslyPlaying) { report("interrupted");return; }
    if (denied) { report("denied");return; }
    if (audio.paused && !inFlight && (audio.currentSrc || audio.getAttribute("src") || audio.querySelector("source[src]") || audio.srcObject)) {
      inFlight=true;
      audio.play().catch(e=>{denied=e.name==="NotAllowedError";}).finally(()=>{inFlight=false;});
    }
    if (!audio.paused && audio.readyState>=2) previouslyPlaying=true;
    report(audio.paused || audio.readyState<2 || audio.seeking ? "waiting" : "playing");
  }
  port.onMessage.addListener(msg=>{
    if (msg.path !== path) return;
    if (msg.seekId !== requested) { requested=msg.seekId; pendingSeek=msg.seek; }
    if (!command || command.paused!==msg.paused) previouslyPlaying=false;
    command=msg;
    if (!timer) timer=setInterval(tick,350);
    tick();
  });
  document.addEventListener("ended",e=>{
    if (!command || e.target!==audio) return;
    e.stopImmediatePropagation(); ended=true; report("end");
  },true);
  port.onDisconnect.addListener(()=>{
    clearInterval(timer); if(command) audio?.pause(); command=null;
  });
})();
