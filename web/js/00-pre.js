// Before anything is drawn: if the launch animation is going to play, keep the library out of sight until it covers the screen, so it can't flash behind it.
(function(){try{
  var j=JSON.parse(localStorage.getItem("kd1")||"null"),s=(j&&j.settings)||{},d=document.documentElement;
  var t=s.theme||"system"; if(t==="system") t=window.matchMedia&&matchMedia("(prefers-color-scheme: light)").matches?"light":"dark";
  if(t==="light"||t==="dark") d.setAttribute("data-theme",t);
  if(j&&s.splash!=="off"&&!(s.splashUntil&&Date.now()<s.splashUntil)&&(s.introDone||(j.links&&j.links.length))){d.classList.add("pre");setTimeout(function(){d.classList.remove("pre")},2500);}
}catch(e){}})();
