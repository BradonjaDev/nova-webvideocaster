package dev.bradonja.novacast.browser

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What [PlayPress.SCRIPT] found. [x] and [y] are fractions of the page's visible area. */
@Serializable
data class PlayPoint(val state: String = "none", val x: Float = 0f, val y: Float = 0f) {
    val isTap: Boolean get() = state == "tap" && x in 0.01f..0.99f && y in 0.01f..0.99f

    /** A "are you human" check: that is the user's to answer, never the app's. */
    val needsUser: Boolean get() = state == "challenge"
}

/**
 * Starts the video of a page the user asked to play, the way a tap on its play button would.
 * It knows no website: it starts the page's own video element, or else names the spot of the play
 * button or of the largest embedded player. Human checks are recognised and left alone.
 */
object PlayPress {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    const val SCRIPT = """(function(){try{
var vis=function(e){var r=e.getBoundingClientRect(),s=getComputedStyle(e);return r.width>1&&r.height>1&&s.visibility!=='hidden'&&s.display!=='none'&&s.opacity!=='0'};
var q=function(s){return Array.prototype.filter.call(document.querySelectorAll(s),vis)};
if(q('iframe[src*="challenges.cloudflare.com"],iframe[src*="hcaptcha.com"],iframe[src*="recaptcha"]:not([src*="size=invisible"]),.cf-turnstile,.h-captcha,.g-recaptcha:not([data-size=invisible])').length)return JSON.stringify({state:'challenge'});
var vs=q('video');
for(var i=0;i<vs.length;i++)if(!vs[i].paused)return JSON.stringify({state:'playing'});
for(var j=0;j<vs.length;j++)if(vs[j].currentSrc||vs[j].querySelector('source')){var p=vs[j].play();if(p&&p.catch)p.catch(function(){});return JSON.stringify({state:'started'})}
var at=function(e){e.scrollIntoView({block:'center',behavior:'instant'});var r=e.getBoundingClientRect();return JSON.stringify({state:'tap',x:(r.left+r.width/2)/innerWidth,y:(r.top+r.height/2)/innerHeight})};
var b=q('.vjs-big-play-button,.jw-icon-display,.plyr__control--overlaid,button[aria-label*="play" i],button[aria-label*="abspielen" i],button[title*="play" i],button[title*="abspielen" i]');
if(b.length)return at(b[0]);
var best=null,score=0;q('iframe,video').forEach(function(e){var r=e.getBoundingClientRect();if(r.width<200||r.height<110)return;
var a=r.width*r.height*((e.tagName==='VIDEO'||e.allowFullscreen||/fullscreen/.test(e.allow||''))?4:1);if(a>score){score=a;best=e}});
return best?at(best):JSON.stringify({state:'none'})}catch(e){return '{}'}})()"""

    fun decode(raw: String?): PlayPoint = runCatching {
        if (raw.isNullOrBlank() || raw == "null") return PlayPoint()
        json.decodeFromString<PlayPoint>(if (raw.startsWith("\"")) json.decodeFromString<String>(raw) else raw)
    }.getOrDefault(PlayPoint())
}
