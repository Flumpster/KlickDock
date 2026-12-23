package app.flump.klickdock

import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Translates a page where it is: the site is loaded as usual and only its text is swapped, so bot checks, logins and forms
 * carry on working. The text goes to Google's free translate address, which isn't an official service and could change.
 */
object PageTranslate {
    class Result(val texts: List<String>, val from: String)

    /** Sends one batch of the page's text. Not for the main thread. Null when it couldn't be translated. */
    fun translate(texts: List<String>, lang: String): Result? = try {
        val c = URL("https://translate.googleapis.com/translate_a/t?client=gtx&sl=auto&tl=" + URLEncoder.encode(lang, "UTF-8") + "&format=text").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 12000; c.readTimeout = 12000
            c.requestMethod = "POST"; c.doOutput = true
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded;charset=UTF-8")
            c.setRequestProperty("User-Agent", Net.UA)
            c.outputStream.use { o -> o.write(texts.joinToString("&") { "q=" + URLEncoder.encode(it, "UTF-8") }.toByteArray()) }
            if (c.responseCode != 200) null else parse(c.inputStream.bufferedReader().use { it.readText() }, texts.size)
        } finally { c.disconnect() }
    } catch (e: Exception) { null }

    // the answer is one entry for each text, either the translation itself or the translation and the language it was in
    private fun parse(body: String, count: Int): Result? {
        val a = JSONArray(body)
        if (a.length() < count) return null
        var from = ""
        val out = (0 until count).map { i ->
            val e = a.get(i)
            if (e is JSONArray) { if (from.isEmpty()) from = e.optString(1); e.getString(0) } else e.toString()
        }
        return Result(out, from)
    }

    /** Set up once in a page. collect() hands out the next batch of text, apply() puts the translations in, restore() undoes it all. */
    val JS = """(function(){if(window.__kdT)return;
var done=new Map(),pending=[],dirty=true,SKIP='script,style,noscript,textarea,code,pre,svg,[translate=no],.notranslate,[contenteditable=""],[contenteditable=true]';
new MutationObserver(function(){dirty=true}).observe(document.documentElement,{childList:true,subtree:true,characterData:true,attributes:true,attributeFilter:['placeholder','title','value']});
function read(n,a){return a?n.getAttribute(a):n.nodeValue}
function write(n,a,v){if(a)n.setAttribute(a,v);else n.nodeValue=v}
function want(n,a,out){var v=read(n,a);if(!v||!/\p{L}/u.test(v))return;var d=done.get(n),e=d&&d[a||''];if(e&&e.set===v)return;out.push({n:n,a:a,v:v})}
function scan(){var out=[],b=document.body;if(!b)return out;
var w=document.createTreeWalker(b,NodeFilter.SHOW_TEXT),n;
while((n=w.nextNode())){var p=n.parentElement;if(p&&!p.closest(SKIP))want(n,null,out)}
b.querySelectorAll('[placeholder],[title],input[type=submit]:not([name]),input[type=button]:not([name])').forEach(function(el){
if(el.closest('[translate=no],.notranslate'))return;
if(el.hasAttribute('placeholder'))want(el,'placeholder',out);
if(el.hasAttribute('title'))want(el,'title',out);
if(el.tagName==='INPUT'&&(el.type==='submit'||el.type==='button'))want(el,'value',out)});
return out}
window.__kdT={
collect:function(){if(!pending.length){if(!dirty)return[];dirty=false;pending=scan()}
var out=[],len=0;for(var i=0;i<pending.length&&out.length<60;i++){var t=pending[i].v.trim();if(out.length&&len+t.length>3000)break;out.push(t.slice(0,4500));len+=t.length}return out},
apply:function(list){pending.splice(0,list.length).forEach(function(x,i){if(read(x.n,x.a)!==x.v)return;
var v=x.v.match(/^\s*/)[0]+list[i]+x.v.match(/\s*${'$'}/)[0],d=done.get(x.n)||{},k=x.a||'';d[k]={was:d[k]&&d[k].set===x.v?d[k].was:x.v,set:v};done.set(x.n,d);write(x.n,x.a,v)});
if(!pending.length)dirty=true},
restore:function(){done.forEach(function(d,n){for(var k in d){var a=k||null;if(read(n,a)===d[k].set)write(n,a,d[k].was)}});done.clear();pending=[];dirty=true}}})();"""
}
