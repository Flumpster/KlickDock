package app.flump.klickdock

/** Harmless files handed to a page in place of a blocked one, for rules written with "redirect=". The names are uBlock Origin's, the contents are KlickDock's own. */
object Standins {
    class File(val mime: String, val text: String, val binary: Boolean)

    private val f0 = File("application/javascript", """(function(){})();""", false)
    private val f1 = File("application/javascript", """(function(){var g=window.google=window.google||{};if(g.ima&&g.ima.VERSION)return;var f=function(){};
function Events(){this.l={}}
Events.prototype.addEventListener=function(t,h,c,scope){[].concat(t).forEach(function(n){(this.l[n]=this.l[n]||[]).push(scope?h.bind(scope):h)},this)};
Events.prototype.removeEventListener=function(t){[].concat(t).forEach(function(n){delete this.l[n]},this)};
Events.prototype.fire=function(t,e){(this.l[t]||[]).slice().forEach(function(h){try{h(e)}catch(x){}})};
function sub(F){F.prototype=Object.create(Events.prototype);return F}
function ErrorEvent(err,ctx){this.type="adError";this.getError=function(){return err};this.getUserRequestContext=function(){return ctx||{}}}
ErrorEvent.Type={AD_ERROR:"adError"};
function AdError(){}AdError.prototype={getErrorCode:function(){return 1009},getVastErrorCode:function(){return 1009},getInnerError:function(){return null},getMessage:function(){return"No ads"},getType:function(){return"adLoadError"},toString:function(){return"AdError 1009: No ads"}};
AdError.ErrorCode={VAST_EMPTY_RESPONSE:1009,UNKNOWN_ERROR:900};AdError.Type={AD_LOAD:"adLoadError",AD_PLAY:"adPlayError"};
var Loader=sub(function(){Events.call(this);var s=new Settings();this.getSettings=function(){return s};this.contentComplete=f;this.destroy=f;
this.requestAds=function(req,ctx){var me=this;setTimeout(function(){me.fire("adError",new ErrorEvent(new AdError(),ctx))},1)}});
function Settings(){var v={};["AutoPlayAdBreaks","CompanionBackfill","DisableCustomPlaybackForIOS10Plus","DisableFlashAds","FeatureFlags","Locale","NumRedirects","PlayerType","PlayerVersion","Ppid","SessionId","VpaidAllowed","VpaidMode","IsCookiesEnabled"].forEach(function(n){this["set"+n]=function(x){v[n]=x};this["get"+n]=function(){return v[n]}},this)}
var Manager=sub(function(){Events.call(this);["collapse","configureAdsManager","destroy","discardAdBreak","expand","init","pause","resize","resume","setVolume","skip","start","stop","updateAdsRenderingSettings","focus"].forEach(function(n){this[n]=f},this);this.getCuePoints=function(){return[]};this.getRemainingTime=function(){return 0};this.getVolume=function(){return 1};this.getAdSkippableState=function(){return false};this.isCustomClickTrackingUsed=function(){return false};this.isCustomPlaybackUsed=function(){return false}});
var AdEvent={Type:{}};"AD_BREAK_READY AD_BUFFERING AD_METADATA AD_PROGRESS ALL_ADS_COMPLETED CLICK COMPLETE CONTENT_PAUSE_REQUESTED CONTENT_RESUME_REQUESTED DURATION_CHANGE FIRST_QUARTILE IMPRESSION INTERACTION LINEAR_CHANGED LOADED LOG MIDPOINT PAUSED RESUMED SKIPPABLE_STATE_CHANGED SKIPPED STARTED THIRD_QUARTILE USER_CLOSE VOLUME_CHANGED VOLUME_MUTED".split(" ").forEach(function(n){AdEvent.Type[n]=n.toLowerCase()});
function Loaded(){}Loaded.Type={ADS_MANAGER_LOADED:"adsManagerLoaded"};
var settings=new Settings();
g.ima={VERSION:"3.0.0",AdsLoader:Loader,AdsManager:Manager,AdDisplayContainer:function(){this.initialize=f;this.destroy=f},AdsRequest:function(){this.setAdWillAutoPlay=f;this.setAdWillPlayMuted=f;this.setContinuousPlayback=f},
AdsRenderingSettings:function(){},ImaSdkSettings:Settings,settings:settings,AdErrorEvent:ErrorEvent,AdError:AdError,AdEvent:AdEvent,AdsManagerLoadedEvent:Loaded,CompanionAdSelectionSettings:function(){},
ViewMode:{FULLSCREEN:"fullscreen",NORMAL:"normal"},UiElements:{AD_ATTRIBUTION:"adAttribution",COUNTDOWN:"countdown"},OmidAccessMode:{},OmidVerificationVendor:{}};
g.ima.ImaSdkSettings.CompanionBackfillMode={ALWAYS:"always",ON_MASTER_AD:"on_master_ad"};g.ima.ImaSdkSettings.VpaidMode={DISABLED:0,ENABLED:1,INSECURE:2};
g.ima.CompanionAdSelectionSettings.CreativeType={ALL:"All",FLASH:"Flash",IMAGE:"Image"};g.ima.CompanionAdSelectionSettings.ResourceType={ALL:"All",HTML:"Html",IFRAME:"IFrame",STATIC:"Static"};g.ima.CompanionAdSelectionSettings.SizeCriteria={IGNORE:"IgnoreSize",SELECT_EXACT_MATCH:"SelectExactMatch",SELECT_NEAR_MATCH:"SelectNearMatch"}})();""", false)
    private val f2 = File("application/javascript", """(function(){var f=function(){},self=function(){return this};
function any(extra){var o={};["addService","setTargeting","setCollapseEmptyDiv","defineSizeMapping","clearTargeting","set","setCategoryExclusion","setClickUrl","setForceSafeFrame","setSafeFrameConfig","updateTargetingFromMap","setConfig"].forEach(function(k){o[k]=self});for(var k in extra)o[k]=extra[k];return o}
var pubads=any({addEventListener:self,removeEventListener:self,enableSingleRequest:f,enableLazyLoad:f,disableInitialLoad:f,collapseEmptyDivs:f,enableVideoAds:f,refresh:f,clear:f,display:f,getSlots:function(){return[]},getTargeting:function(){return[]},getTargetingKeys:function(){return[]},setRequestNonPersonalizedAds:self,setPrivacySettings:self,setPublisherProvidedId:self,setLocation:self,setCentering:f,updateCorrelator:f,isInitialLoadDisabled:function(){return true}});
var builder={addSize:self,build:function(){return null}};
var g=window.googletag||{};var cmd=g.cmd||[];
g.apiReady=true;g.pubadsReady=true;g.pubads=function(){return pubads};g.enableServices=f;g.display=f;g.destroySlots=f;g.setAdIframeTitle=f;g.getVersion=function(){return""};
g.defineSlot=function(){return any({getSlotElementId:function(){return""},getAdUnitPath:function(){return""},getTargeting:function(){return[]},getTargetingKeys:function(){return[]}})};g.defineOutOfPageSlot=g.defineSlot;
g.companionAds=function(){return any({enableSyncLoading:f,setRefreshUnfilledSlots:f,addEventListener:self})};g.content=function(){return any({})};g.sizeMapping=function(){return builder};g.setConfig=f;
g.cmd={push:function(){for(var i=0;i<arguments.length;i++)try{arguments[i]()}catch(e){}return 1}};
window.googletag=g;for(var i=0;i<cmd.length;i++)g.cmd.push(cmd[i])})();""", false)
    private val f3 = File("application/javascript", """(function(){var q=window.adsbygoogle;var n={loaded:true,push:function(o){try{if(o&&o.params&&o.params.google_ad_client&&typeof o.callback==="function")o.callback()}catch(e){}}};
window.adsbygoogle=n;if(q&&q.length)for(var i=0;i<q.length;i++)n.push(q[i]);
var l=document.querySelectorAll("ins.adsbygoogle");for(var j=0;j<l.length;j++)l[j].setAttribute("data-adsbygoogle-status","done")})();""", false)
    private val f4 = File("application/javascript", """(function(){var w=window,done=function(a){try{if(a&&typeof a.eventCallback==="function")setTimeout(a.eventCallback,1)}catch(e){}};
w.ga=w.ga||function(){};var d=w.dataLayer;if(d&&d.push){if(d.hide&&d.hide.end){try{d.hide.end()}catch(e){}}for(var i=0;i<d.length;i++)done(d[i]);var p=d.push;d.push=function(a){done(a);return p.apply(d,arguments)}}
var h=document.documentElement;h.className=h.className.replace("async-hide","")})();""", false)
    private val f5 = File("application/javascript", """(function(){var name=window.GoogleAnalyticsObject||"ga",old=window[name];
var tr={get:function(k){return k==="clientId"?"0":""},set:function(){},send:function(){}};
function hit(a){try{for(var i=a.length-1;i>=0;i--){var x=a[i];if(typeof x==="function"){setTimeout(x,1,tr);return}if(x&&typeof x.hitCallback==="function"){setTimeout(x.hitCallback,1);return}}}catch(e){}}
var ga=function(){hit(arguments)};ga.create=function(){return tr};ga.getByName=function(){return tr};ga.getAll=function(){return[tr]};ga.remove=function(){};ga.loaded=true;
window[name]=ga;var q=old&&old.q;if(q)for(var i=0;i<q.length;i++)hit(q[i]);var h=window.dataLayer;if(h&&h.hide&&h.hide.end)try{h.hide.end()}catch(e){}})();""", false)
    private val f6 = File("application/javascript", """(function(){var f=function(){},t={_trackPageview:f,_trackEvent:f,_setAccount:f,_link:f,_linkByPost:function(){},_getLinkerUrl:function(u){return u}};
["_setDomainName","_setAllowLinker","_setCustomVar","_setSampleRate","_addTrans","_addItem","_trackTrans","_initData","_setVar","_trackTiming","_trackSocial"].forEach(function(k){t[k]=f});
function push(a){try{if(typeof a==="function")a();else if(a&&a[0]==="_link"&&a[1])location.assign(a[1])}catch(e){}}
var q=window._gaq;window._gaq={push:function(){for(var i=0;i<arguments.length;i++)push(arguments[i])}};
window._gat={_getTracker:function(){return t},_createTracker:function(){return t},_getTrackerByName:function(){return t},_anonymizeIp:f};
if(q&&q.length)for(var i=0;i<q.length;i++)push(q[i])})();""", false)
    private val f7 = File("application/javascript", """(function(){})();""", false)
    private val f8 = File("application/javascript", """(function(){var f=function(){};function F(){}F.get=function(o,c){var cb=typeof o==="function"?o:c;if(cb)setTimeout(cb,1,[]);return Promise.resolve([])};F.getPromise=function(){return Promise.resolve([])};F.getV18=function(){return{}};F.x64hash128=function(){return""};F.prototype.get=function(c){if(c)setTimeout(c,1,"",[])};window.Fingerprint2=F})();""", false)
    private val f9 = File("application/javascript", """(function(){var v={get:function(){return Promise.resolve({visitorId:"0",components:{},confidence:{score:0}})}};window.FingerprintJS={load:function(){return Promise.resolve(v)},hashComponents:function(){return""}}})();""", false)
    private val f10 = File("application/javascript", """(function(){var a=window.apstag||{},q=a._Q||[];window.apstag={init:function(o,cb){if(cb)cb()},fetchBids:function(o,cb){if(cb)setTimeout(cb,1,[])},setDisplayBids:function(){},targetingKeys:function(){return[]}};
for(var i=0;i<q.length;i++){var c=q[i];if(c&&window.apstag[c[0]])window.apstag[c[0]].apply(null,[].slice.call(c[1]||[]))}})();""", false)
    private val f11 = File("application/javascript", """(function(){var f=function(){};window.amznads={appendScriptTag:f,appendTargetingToAdServerUrl:f,appendTargetingToQueryString:f,clearTargetingFromGPTAsync:f,doAllTasks:f,doGetAdsAsync:f,doTask:f,detectIframeAndGetURL:f,getAds:f,getAdsAsync:f,getAdsCallback:f,getDisplayAds:f,getKeys:f,getReferrerURL:f,getScriptSource:f,getTargeting:f,getTokens:f,getValidMilliseconds:f,getVideoAds:f,getVideoAdsAsync:f,getVideoAdsCallback:f,handleCallBack:f,hasAds:f,renderAd:f,saveAds:f,setTargeting:f,setTargetingForGPTAsync:f,setTargetingForGPTSync:f,tryGetAdsAsync:f,updateAds:f};window.amzn_ads=window.amzn_ads||f;window.aax_write=window.aax_write||f;window.aax_render_ad=window.aax_render_ad||f})();""", false)
    private val f12 = File("application/javascript", """(function(){function B(){}var p=B.prototype;p.setOption=p.clearEvent=p.emitEvent=p.check=function(){return this};p.onDetected=function(){return this};p.onNotDetected=function(c){if(c)setTimeout(c,1);return this};p.on=function(d,c){return d?this:this.onNotDetected(c)};
["FuckAdBlock","BlockAdBlock","SniffAdBlock","FuckAdBlok"].forEach(function(n){window[n]=B});["fuckAdBlock","blockAdBlock","sniffAdBlock"].forEach(function(n){window[n]=new B()})})();""", false)
    private val f13 = File("application/javascript", """window.canRunAds=true;window.isAdBlockActive=false;""", false)
    private val f14 = File("application/javascript", """window.COMSCORE={purge:function(){window._comscore=[]},beacon:function(){}};window._comscore=window._comscore||[];""", false)
    private val f15 = File("application/javascript", """(function(){var f=function(){};window.OBR=window.OBR||{};["callClick","callLoadMore","callRecs","callUserZapping","callWhatIs","cancelRecommendation","cancelRecs","closeCard","closeModal","closeTbx","errorInjectionHandler","getCountOfRecs","getStat","imageError","manualVideoClicked","onOdbReturn","onVideoClick","pagerLoad","recClicked","refreshSpecificWidget","renderSpaWidgets","refreshWidget","reloadWidget","researchWidget","returnedError","returnedHtmlData","returnedIrdData","returnedJsonData","scrollLoad","showDescription","showRecInIframe","userZappingCallback","zappingFormAction"].forEach(function(n){window.OBR.extern=window.OBR.extern||{};window.OBR.extern[n]=f})})();""", false)
    private val f16 = File("application/javascript", """window.google_ad_status=1;""", false)
    private val f17 = File("text/plain", """""", false)
    private val f18 = File("text/html", """<!DOCTYPE html><html><head></head><body></body></html>""", false)
    private val f19 = File("text/css", """""", false)
    private val f20 = File("text/xml", """<?xml version="1.0" encoding="UTF-8"?><VAST version="2.0"></VAST>""", false)
    private val f21 = File("text/xml", """<?xml version="1.0" encoding="UTF-8"?><VAST version="3.0"></VAST>""", false)
    private val f22 = File("text/xml", """<?xml version="1.0" encoding="UTF-8"?><VAST version="4.0"></VAST>""", false)
    private val f23 = File("text/xml", """<?xml version="1.0" encoding="UTF-8"?><vmap:VMAP xmlns:vmap="http://www.iab.net/videosuite/vmap" version="1.0"></vmap:VMAP>""", false)
    private val f24 = File("image/gif", """R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7""", true)
    private val f25 = File("image/png", """iVBORw0KGgoAAAANSUhEUgAAAAIAAAACCAYAAABytg0kAAAAC0lEQVR42mNgQAcAABIAAeRVjecAAAAASUVORK5CYII=""", true)
    private val f26 = File("image/png", """iVBORw0KGgoAAAANSUhEUgAAAAMAAAACCAYAAACddGYaAAAAC0lEQVR42mNgwAUAABoAAS+Yl6YAAAAASUVORK5CYII=""", true)
    private val f27 = File("image/png", """iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAAGklEQVR42u3BAQEAAACCIP+vbkhAAQAAAO8GECAAAcm1w7EAAAAASUVORK5CYII=""", true)
    private val f28 = File("audio/mpeg", """/+M4wAAAAAAAAAAAAEluZm8AAAAPAAAABAAAAfgAkpKSkpKSkpKSkpKSkpKSkpKSkpKSkpKStra2tra2tra2tra2tra2tra2tra2tra2ttvb29vb29vb29vb29vb29vb29vb29vb29v/////////////////////////////////AAAAAExhdmM2MC4zMQAAAAAAAAAAAAAAACQDoAAAAAAAAAH4QRrVIQAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA/+MYxAAAAANIAAAAAExBTUUzLjEwMFVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVV/+MYxDsAAANIAAAAAFVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVV/+MYxHYAAANIAAAAAFVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVV/+MYxLEAAANIAAAAAFVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVV""", true)
    private val f29 = File("video/mp4", """AAAAIGZ0eXBpc29tAAACAGlzb21pc28yYXZjMW1wNDEAAAMpbW9vdgAAAGxtdmhkAAAAAAAAAAAAAAAAAAAD6AAAA+gAAQAAAQAAAAAAAAAAAAAAAAEAAAAAAAAAAAAAAAAAAAABAAAAAAAAAAAAAAAAAABAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAgAAAlN0cmFrAAAAXHRraGQAAAADAAAAAAAAAAAAAAABAAAAAAAAA+gAAAAAAAAAAAAAAAAAAAAAAAEAAAAAAAAAAAAAAAAAAAABAAAAAAAAAAAAAAAAAABAAAAAABAAAAAQAAAAAAAkZWR0cwAAABxlbHN0AAAAAAAAAAEAAAPoAAAAAAABAAAAAAHLbWRpYQAAACBtZGhkAAAAAAAAAAAAAAAAAABAAAAAQABVxAAAAAAALWhkbHIAAAAAAAAAAHZpZGUAAAAAAAAAAAAAAABWaWRlb0hhbmRsZXIAAAABdm1pbmYAAAAUdm1oZAAAAAEAAAAAAAAAAAAAACRkaW5mAAAAHGRyZWYAAAAAAAAAAQAAAAx1cmwgAAAAAQAAATZzdGJsAAAAtnN0c2QAAAAAAAAAAQAAAKZhdmMxAAAAAAAAAAEAAAAAAAAAAAAAAAAAAAAAABAAEABIAAAASAAAAAAAAAABFUxhdmM2MC4zMS4xMDIgbGlieDI2NAAAAAAAAAAAAAAAGP//AAAALGF2Y0MBQsAK/+EAFWdCwAraewEQAAADABAAAAMAQPEiagEABGjOPIAAAAAQcGFzcAAAAAEAAAABAAAAFGJ0cnQAAAAAAAAUyAAAFMgAAAAYc3R0cwAAAAAAAAABAAAAAgAAIAAAAAAUc3RzcwAAAAAAAAABAAAAAQAAABxzdHNjAAAAAAAAAAEAAAABAAAAAgAAAAEAAAAcc3RzegAAAAAAAAAAAAAAAgAAApAAAAAJAAAAFHN0Y28AAAAAAAAAAQAAA1kAAABidWR0YQAAAFptZXRhAAAAAAAAACFoZGxyAAAAAAAAAABtZGlyYXBwbAAAAAAAAAAAAAAAAC1pbHN0AAAAJal0b28AAAAdZGF0YQAAAAEAAAAATGF2ZjYwLjE2LjEwMAAAAAhmcmVlAAACoW1kYXQAAAJ6BgX//3bcRem95tlIt5Ys2CDZI+7veDI2NCAtIGNvcmUgMTY0IHIzMTA4IDMxZTE5ZjkgLSBILjI2NC9NUEVHLTQgQVZDIGNvZGVjIC0gQ29weWxlZnQgMjAwMy0yMDIzIC0gaHR0cDovL3d3dy52aWRlb2xhbi5vcmcveDI2NC5odG1sIC0gb3B0aW9uczogY2FiYWM9MCByZWY9MSBkZWJsb2NrPTE6MDowIGFuYWx5c2U9MHgxOjB4MSBtZT1oZXggc3VibWU9MiBwc3k9MSBwc3lfcmQ9MS4wMDowLjAwIG1peGVkX3JlZj0wIG1lX3JhbmdlPTE2IGNocm9tYV9tZT0xIHRyZWxsaXM9MCA4eDhkY3Q9MCBjcW09MCBkZWFkem9uZT0yMSwxMSBmYXN0X3Bza2lwPTEgY2hyb21hX3FwX29mZnNldD0wIHRocmVhZHM9MSBsb29rYWhlYWRfdGhyZWFkcz0xIHNsaWNlZF90aHJlYWRzPTAgbnI9MCBkZWNpbWF0ZT0xIGludGVybGFjZWQ9MCBibHVyYXlfY29tcGF0PTAgc3RpdGNoYWJsZT0xIGNvbnN0cmFpbmVkX2ludHJhPTAgYmZyYW1lcz0wIHdlaWdodHA9MCBrZXlpbnQ9MjUwIGtleWludF9taW49MiBzY2VuZWN1dD00MCBpbnRyYV9yZWZyZXNoPTAgcmNfbG9va2FoZWFkPTEwIHJjPWNyZiBtYnRyZWU9MSBjcmY9MjMuMCBxY29tcD0wLjYwIHFwbWluPTAgcXBtYXg9NjkgcXBzdGVwPTQgaXBfcmF0aW89MS40MCBhcT0xOjEuMDAAgAAAAA5liIQF////D0UAAT3/gAAAAAVBmiAV9Q==""", true)

    private val byName = mapOf(
        "noopjs" to f0, "noop.js" to f0, "google-ima.js" to f1, "google-ima" to f1,
        "google-ima3" to f1, "googletagservices_gpt.js" to f2, "googletagservices.com/gpt.js" to f2, "googlesyndication_adsbygoogle.js" to f3,
        "googlesyndication.com/adsbygoogle.js" to f3, "googletagmanager_gtm.js" to f4, "googletagmanager.com/gtm.js" to f4, "google-analytics_analytics.js" to f5,
        "google-analytics.com/analytics.js" to f5, "google-analytics_ga.js" to f6, "google-analytics.com/ga.js" to f6, "google-analytics_cx_api.js" to f7,
        "google-analytics.com/cx/api.js" to f7, "fingerprint2.js" to f8, "fingerprint3.js" to f9, "amazon_apstag.js" to f10,
        "amazon_ads.js" to f11, "amazon-adsystem.com/aax2/amzn_ads.js" to f11, "fuckadblock.js-3.2.0" to f12, "nofab.js" to f12,
        "nobab.js" to f12, "nobab2.js" to f12, "prebid-ads.js" to f13, "scorecardresearch_beacon.js" to f14,
        "scorecardresearch.com/beacon.js" to f14, "outbrain-widget.js" to f15, "widgets.outbrain.com/outbrain.js" to f15, "doubleclick_instream_ad_status.js" to f16,
        "doubleclick.net/instream/ad_status.js" to f16, "nooptext" to f17, "noop.txt" to f17, "empty" to f17,
        "noopframe" to f18, "noop.html" to f18, "noopcss" to f19, "noop.css" to f19,
        "noopvast-2.0" to f20, "noop-vast2.xml" to f20, "noopvast-3.0" to f21, "noop-vast3.xml" to f21,
        "noopvast-4.0" to f22, "noop-vast4.xml" to f22, "noopvmap-1.0" to f23, "noop-vmap1.0.xml" to f23,
        "noop-vmap1.xml" to f23, "1x1.gif" to f24, "1x1-transparent.gif" to f24, "2x2.png" to f25,
        "2x2-transparent.png" to f25, "3x2.png" to f26, "3x2-transparent.png" to f26, "32x32.png" to f27,
        "32x32-transparent.png" to f27, "noopmp3-0.1s" to f28, "noop-0.1s.mp3" to f28, "noopmp4-1s" to f29,
        "noop-1s.mp4" to f29,
    )

    fun get(name: String): File? = byName[name]
}
