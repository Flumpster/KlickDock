// Before anything is drawn: if the launch animation is going to play, keep the library out of sight until it covers the screen, so it can't flash behind it.
(function(){try{
  var j=JSON.parse(localStorage.getItem("kd1")||"null"),s=(j&&j.settings)||{},d=document.documentElement;
  var t=s.theme||"system"; if(t==="system") t=window.matchMedia&&matchMedia("(prefers-color-scheme: light)").matches?"light":"dark";
  if(t==="light"||t==="dark") d.setAttribute("data-theme",t);
  var k=t==="light"?s.themeLight:s.themeDark; if(k&&/^[a-z]+$/.test(k)) d.setAttribute("data-kth",k);
  // set when the app has only reloaded itself, which needs no launch animation
  window.__quick=!!(window.Android&&Android.quickStart&&Android.quickStart());
  // the same when an update has just reopened the app
  if(window.Android&&Android.justUpdated&&Android.justUpdated()) window.__quick=true;
  if(!window.__quick&&j&&s.splash!=="off"&&!(s.splashUntil&&Date.now()<s.splashUntil)&&(s.introDone||(j.links&&j.links.length))){d.classList.add("pre");setTimeout(function(){d.classList.remove("pre")},2500);}
}catch(e){}})();
