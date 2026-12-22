package dev.bradonja.novacast.detect

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class DomTrack(val src: String = "", val label: String = "", val lang: String = "", val kind: String = "")

@Serializable
data class DomVideo(
    val src: String = "",
    val sources: List<String> = emptyList(),
    val types: List<String> = emptyList(),
    val poster: String = "",
    val duration: Double = 0.0,
    val w: Int = 0,
    val h: Int = 0,
    val paused: Boolean = true,
    val ct: Double = 0.0,
    val audio: Boolean = false,
    val tracks: List<DomTrack> = emptyList(),
)

@Serializable
data class DomScanResult(
    val url: String = "",
    val title: String = "",
    val ogTitle: String = "",
    val ogImage: String = "",
    val videos: List<DomVideo> = emptyList(),
)

object DomScan {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    /**
     * Read-only snapshot of the page's media elements. It is evaluated by the app and its return
     * value is read by the app; the page gets no object, no callback and no bridge to call into.
     * Everything it returns is treated as untrusted text.
     */
    const val SCRIPT = """(function(){try{
var abs=function(u){try{return u?new URL(u,document.baseURI).href:''}catch(e){return ''}};
var meta=function(p){var m=document.querySelector('meta[property="'+p+'"],meta[name="'+p+'"]');return m?(m.content||''):''};
var out={url:location.href,title:document.title||'',ogTitle:meta('og:title'),ogImage:abs(meta('og:image')),videos:[]};
var docs=[document];
try{var fr=document.querySelectorAll('iframe');for(var i=0;i<fr.length&&i<12;i++){try{if(fr[i].contentDocument)docs.push(fr[i].contentDocument)}catch(e){}}}catch(e){}
for(var d=0;d<docs.length;d++){var els=docs[d].querySelectorAll('video,audio');
for(var k=0;k<els.length&&out.videos.length<24;k++){var el=els[k];var v={src:abs(el.currentSrc||el.src),sources:[],types:[],poster:abs(el.poster),
duration:isFinite(el.duration)?el.duration:0,w:el.videoWidth||0,h:el.videoHeight||0,paused:!!el.paused,ct:el.currentTime||0,audio:el.tagName==='AUDIO',tracks:[]};
var ss=el.querySelectorAll('source');for(var s=0;s<ss.length&&s<8;s++){v.sources.push(abs(ss[s].src));v.types.push(ss[s].type||'')}
var ts=el.querySelectorAll('track');for(var t=0;t<ts.length&&t<12;t++){v.tracks.push({src:abs(ts[t].src),label:ts[t].label||'',lang:ts[t].srclang||'',kind:ts[t].kind||''})}
out.videos.push(v)}}
return JSON.stringify(out)}catch(e){return '{}'}})()"""

    /** [raw] is what `evaluateJavascript` hands back: a JSON string literal containing JSON. */
    fun parse(raw: String?): DomScanResult? {
        if (raw.isNullOrBlank() || raw == "null") return null
        return try {
            val inner = if (raw.startsWith("\"")) json.decodeFromString<String>(raw) else raw
            json.decodeFromString<DomScanResult>(inner)
        } catch (_: Exception) {
            null
        }
    }
}
