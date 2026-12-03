package cn.callfans.admin.lite;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 手机扫码观看：管理接口（需登录，本机）和手机端公开接口（凭令牌，局域网）。 */
@RestController
@ConditionalOnProperty(name = "callfans.lite.usb.enabled", havingValue = "true", matchIfMissing = true)
public class LiteLanController {
    private final LiteLanShareService lan;
    private final LiteDeviceScreenService screen;
    @org.springframework.beans.factory.annotation.Value("${callfans.lite.lan.csp:true}")
    private boolean csp;

    public LiteLanController(LiteLanShareService lan, LiteDeviceScreenService screen) { this.lan = lan; this.screen = screen; }

    // ---------------- 管理（登录后，本机）----------------

    /** 开启共享并为设备生成观看地址。返回可扫码的 URL。 */
    @PostMapping("/social/lite/device/{id}/share")
    public ResponseEntity<?> share(@PathVariable long id, @RequestParam(defaultValue = "true") boolean control) {
        try {
            List<String> ips = LiteLanShareService.lanAddresses();
            if (ips.isEmpty()) return err("没有找到局域网地址：请让电脑和手机连到同一个 Wi-Fi/路由器");
            lan.enable(ips);
            String token = lan.createShare(id, control);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", 200);
            m.put("url", (lan.isHttps() ? "https://" : "http://") + ips.get(0) + ":" + lan.port() + "/lan/v/" + token);
            m.put("addresses", ips);
            m.put("control", control);
            m.put("https", lan.isHttps());
            m.put("expiresInSeconds", LiteLanShareService.TTL_MS / 1000);
            return ResponseEntity.ok(m);
        } catch (LiteDeviceScreenService.DeviceUnavailable | IOException e) {
            return err(e.getMessage());
        }
    }

    /** 关闭局域网共享并吊销所有令牌。 */
    @PostMapping("/social/lite/lan/stop")
    public Map<String, Object> stop() { lan.disable(); return Map.of("code", 200, "msg", "ok"); }

    @GetMapping("/social/lite/lan/status")
    public Map<String, Object> status() { return Map.of("code", 200, "enabled", lan.isEnabled(), "port", lan.port()); }

    // ---------------- 手机端（凭令牌）----------------

    @GetMapping(value = "/lan/v/{token}", produces = "text/html;charset=UTF-8")
    public ResponseEntity<String> page(@PathVariable String token, HttpServletResponse resp) {
        resp.setHeader("Referrer-Policy", "no-referrer");
        // 只允许加载本机（这台电脑）提供的脚本和资源：官方 SDK 会尝试从厂商 CDN 下载备用解码器，而这些脚本能控制设备，不允许
        if (csp) resp.setHeader("Content-Security-Policy", "default-src 'self'; script-src 'self' 'unsafe-inline' 'unsafe-eval' blob:; worker-src 'self' blob:; "
                + "connect-src 'self' ws: wss: blob:; img-src 'self' data: blob:; media-src 'self' blob: mediastream:; style-src 'self' 'unsafe-inline'; object-src 'none'; base-uri 'none'; frame-ancestors 'none'");
        resp.setHeader("X-Content-Type-Options", "nosniff");
        if (lan.resolve(token) < 0) return ResponseEntity.status(410).cacheControl(CacheControl.noStore())
                .body("<!doctype html><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'><body style='font:16px sans-serif;padding:24px'>链接已失效，请回到电脑上重新生成二维码。");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(VIEWER_HTML);
    }

    /** 页面启动时询问这个令牌能不能操作。 */
    @GetMapping("/lan/info/{token}")
    public ResponseEntity<?> info(@PathVariable String token) {
        if (lan.resolve(token) < 0) return ResponseEntity.status(410).build();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("control", lan.canControl(token));
        lan.bgsNode(token).ifPresent(n -> m.put("bgs", Map.of("pad", n.padCode())));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(m);
    }

    /**
     * 截图模式下的操作入口（实时模式的操作走 WebSocket）。坐标用 0–1 的比例，服务端按设备真实分辨率换算；
     * 实际注入仍经过 LiteDeviceScreenService.input 的参数校验。
     */
    @PostMapping("/lan/input/{token}")
    public ResponseEntity<?> input(@PathVariable String token, @RequestBody Map<String, Object> b) {
        long id = lan.resolve(token);
        if (id < 0) return ResponseEntity.status(410).build();
        if (!lan.canControl(token)) return ResponseEntity.status(403).body(Map.of("code", 403, "msg", "这个二维码只允许观看"));
        try {
            String type = String.valueOf(b.get("type"));
            Map<String, Object> a = new LinkedHashMap<>();
            if ("tap".equals(type) || "swipe".equals(type) || "longpress".equals(type)) {
                LiteDeviceScreenService.Frame f = screen.screen(id, 200, 40);
                a.put("x", scale(b.get("fx"), f.nativeWidth()));
                a.put("y", scale(b.get("fy"), f.nativeHeight()));
                if ("swipe".equals(type)) {
                    a.put("x2", scale(b.get("fx2"), f.nativeWidth()));
                    a.put("y2", scale(b.get("fy2"), f.nativeHeight()));
                    a.put("duration", b.get("duration") instanceof Number n ? Math.max(100, Math.min(1500, n.intValue())) : 300);
                }
            } else if ("key".equals(type)) {
                a.put("key", b.get("key"));
            } else {
                return err("不支持的操作");
            }
            screen.input(id, type, a);
            return ResponseEntity.ok(Map.of("code", 200));
        } catch (IllegalArgumentException | LiteDeviceScreenService.DeviceUnavailable e) {
            return err(e.getMessage());
        }
    }

    private static int scale(Object frac, int max) {
        if (!(frac instanceof Number n)) throw new IllegalArgumentException("缺少坐标");
        double v = n.doubleValue();
        if (v < 0 || v > 1) throw new IllegalArgumentException("坐标超出范围");
        return Math.min(max - 1, (int) Math.round(v * (max - 1)));
    }

    /** 官方 BgsSdk（厂商提供的 camera_simulation 演示项目里的 BgsSdk.min.1.54.0.js，原样未改动）。 */
    @GetMapping(value = "/lan/bgs.js", produces = "application/javascript;charset=UTF-8")
    public ResponseEntity<byte[]> bgs() throws IOException {
        try (var in = LiteLanController.class.getResourceAsStream("/lan/bgs.js")) {
            if (in == null) return ResponseEntity.notFound().build();
            return ResponseEntity.ok().cacheControl(CacheControl.maxAge(java.time.Duration.ofDays(7)).cachePublic()).body(in.readAllBytes());
        }
    }

    /** 官方 SDK 的备用解码器（原本从厂商 CDN 下载）：固定五个文件（含 AAC 音频解码器，iPhone 无 MSE 时需要），随应用提供，白名单文件名，不接受任何其他路径。 */
    private static final Map<String, String> DEC = Map.of(
            "ffmpeg.v2.min.js", "application/javascript;charset=UTF-8",
            "DecoderH264v3.min.js", "application/javascript;charset=UTF-8",
            "vcodec-wasm-v1.wasm", "application/wasm",
            "faad2.min.js", "application/javascript;charset=UTF-8",
            "vcodec-faad-v1.wasm", "application/wasm");

    @GetMapping("/lan/dec/{name}")
    public ResponseEntity<byte[]> dec(@PathVariable String name) throws IOException {
        String type = DEC.get(name);
        if (type == null) return ResponseEntity.notFound().build();
        try (var in = LiteLanController.class.getResourceAsStream("/lan/dec/" + name)) {
            if (in == null) return ResponseEntity.notFound().build();
            return ResponseEntity.ok().contentType(MediaType.parseMediaType(type)).cacheControl(CacheControl.maxAge(java.time.Duration.ofDays(7)).cachePublic()).body(in.readAllBytes());
        }
    }

    /** 软解码器脚本（WASM 内联，约 180KB）。内容固定，可缓存。 */
    @GetMapping(value = "/lan/h264.js", produces = "application/javascript;charset=UTF-8")
    public ResponseEntity<byte[]> h264() throws IOException {
        try (var in = LiteLanController.class.getResourceAsStream("/lan/h264.js")) {
            if (in == null) return ResponseEntity.notFound().build();
            return ResponseEntity.ok().cacheControl(CacheControl.maxAge(java.time.Duration.ofDays(7)).cachePublic()).body(in.readAllBytes());
        }
    }

    /** 旧浏览器的兜底：JPEG 截图。 */
    @GetMapping("/lan/snap/{token}")
    public ResponseEntity<?> snap(@PathVariable String token, @RequestParam(defaultValue = "540") int w) {
        long id = lan.resolve(token);
        if (id < 0) return ResponseEntity.status(410).build();
        try {
            LiteDeviceScreenService.Frame f = screen.screen(id, Math.max(200, Math.min(w, 1080)), 60);
            return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG).cacheControl(CacheControl.noStore()).body(f.jpeg());
        } catch (LiteDeviceScreenService.DeviceUnavailable e) {
            return ResponseEntity.status(409).contentType(MediaType.TEXT_PLAIN).body(e.getMessage().getBytes(StandardCharsets.UTF_8));
        }
    }

    private static ResponseEntity<Map<String, Object>> err(String m) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("code", 409);
        r.put("msg", m);
        return ResponseEntity.status(409).body(r);
    }

    /** 手机端页面：单文件、无外部依赖。有 WebCodecs（iOS 16.4+、Android Chrome 94+）就播实时 H.264，否则每 0.5 秒取一张截图。只读。 */
    static final String VIEWER_HTML = """
<!doctype html><html lang="zh-CN"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover,user-scalable=no">
<meta name="referrer" content="no-referrer"><title>设备投屏</title>
<style>
html,body{margin:0;height:100%;background:#0b0b0c;color:#e6e8ef;font:14px -apple-system,BlinkMacSystemFont,"PingFang SC","Segoe UI",sans-serif;overflow:hidden}
#stage{position:fixed;inset:0;display:flex;align-items:center;justify-content:center;padding:env(safe-area-inset-top) env(safe-area-inset-right) env(safe-area-inset-bottom) env(safe-area-inset-left)}
canvas,img{max-width:100%;max-height:100%;object-fit:contain;display:none;background:#000}
#msg{position:fixed;left:0;right:0;top:38%;text-align:center;padding:0 24px;line-height:1.6}
#bar{position:fixed;left:0;right:0;top:calc(6px + env(safe-area-inset-top));text-align:center;font-size:12px;color:#8b90a0;pointer-events:none;z-index:2}
#stage{bottom:0}body.ctl #stage{bottom:calc(46px + env(safe-area-inset-bottom))}
canvas,img{touch-action:none;-webkit-user-select:none;user-select:none;-webkit-touch-callout:none}
#cm{position:fixed;top:calc(34px + env(safe-area-inset-top));left:8px;right:8px;z-index:4;margin:0 auto;max-width:360px;height:30px;padding:0 12px;border:1px solid #3a3d4a;border-radius:15px;background:rgba(20,20,24,.82);color:#c9ccd8;font-size:12px}#cm.on{border-color:#2f8f5b;color:#8be0b0}#cm.warn{border-color:#a8742a;color:#f0c27a}#cm[hidden]{display:none}
#sp{position:fixed;top:calc(4px + env(safe-area-inset-top));left:8px;z-index:4;width:34px;height:26px;border:1px solid #3a3d4a;border-radius:13px;background:rgba(20,20,24,.7);font-size:14px;line-height:1;padding:0}#sp[hidden]{display:none}\n#hd{position:fixed;top:calc(4px + env(safe-area-inset-top));right:8px;z-index:4;height:26px;padding:0 10px;border:1px solid #3a3d4a;border-radius:13px;background:rgba(20,20,24,.7);color:#c9ccd8;font-size:12px}
#bgs{width:100%;height:100%}#bgs video,#bgs canvas{display:block!important;touch-action:none;max-width:100%}
#bgs canvas{clip-path:inset(0 0.74% 0 0)} /* 解码画布宽度补齐到 16 的倍数（1088），右侧多出的 8 像素是绿的，裁掉 */
#nav{display:none;position:fixed;left:0;right:0;bottom:0;height:calc(46px + env(safe-area-inset-bottom));padding-bottom:env(safe-area-inset-bottom);background:#000;justify-content:space-evenly;align-items:center;z-index:3}
body.ctl #nav{display:flex}
#nav button{width:72px;height:40px;border:0;border-radius:20px;background:transparent;color:#d9dce4;padding:0}
#nav button:active{background:rgba(255,255,255,.22)}
#nav svg{width:22px;height:22px;fill:none;stroke:currentColor;stroke-width:2.2}#nav .f{fill:currentColor;stroke:none}
</style></head><body>
<div id="stage"><canvas id="c"></canvas><img id="i" alt=""></div>
<div id="msg">正在连接设备…</div><div id="bar"></div>
<button id="hd" aria-label="切换清晰度"></button><button id="cm" hidden></button><button id="sp" hidden></button>
<nav id="nav"><button id="kb" aria-label="返回"><svg viewBox="0 0 24 24"><path class="f" d="M16 5 7 12l9 7z"/></svg></button><button id="kh" aria-label="主页"><svg viewBox="0 0 24 24"><circle cx="12" cy="12" r="6.2"/></svg></button><button id="kr" aria-label="最近任务"><svg viewBox="0 0 24 24"><rect x="6" y="6" width="12" height="12" rx="2.6"/></svg></button></nav>
<script>
(function(){
var token=location.pathname.split('/').pop(),msg=document.getElementById('msg'),bar=document.getElementById('bar'),cv=document.getElementById('c'),im=document.getElementById('i');
function say(t){msg.textContent=t;msg.style.display=t?'block':'none'}
function mode(m){bar.textContent=m}
function useSnap(why){
  mode('截图模式'+(why?'（'+why+'）':'')+(ctl?'':' · 仅观看'));var busy=false,stop=false;
  function tick(){ if(stop||busy||document.hidden) return; busy=true;
    var n=new Image(); n.onload=function(){im.src=n.src;im.style.display='block';cv.style.display='none';say('');busy=false};
    n.onerror=function(){busy=false;fetch('/lan/snap/'+token).then(function(r){if(r.status===410){stop=true;say('链接已失效，请在电脑上重新扫码')}else r.text().then(function(t){say(t||'无法获取画面')})}).catch(function(){say('连接中断，正在重试…')})};
    n.src='/lan/snap/'+token+'?t='+Date.now(); }
  setInterval(tick,500); tick();
}
function codecOf(cfg){for(var i=0;i+4<cfg.length;i++){var s4=cfg[i]==0&&cfg[i+1]==0&&cfg[i+2]==0&&cfg[i+3]==1,s3=cfg[i]==0&&cfg[i+1]==0&&cfg[i+2]==1;if(!s3&&!s4)continue;var n=i+(s4?4:3);if((cfg[n]&31)==7&&n+3<cfg.length){return{profile:cfg[n+1],str:'avc1.'+[cfg[n+1],cfg[n+2],cfg[n+3]].map(function(x){return('0'+x.toString(16)).slice(-2)}).join('')}}}return null}
var fpsN=0,fpsT=0;function fps(label){fpsN++;var n=performance.now();if(!fpsT)fpsT=n;if(n-fpsT>1000){mode(label+' '+Math.round(fpsN*1000/(n-fpsT))+' 帧/秒'+(ctl?'':' · 仅观看'));fpsN=0;fpsT=n}}
function loadScript(src,cb){var s=document.createElement('script');s.src=src;s.onload=function(){cb(true)};s.onerror=function(){cb(false)};document.head.appendChild(s)}
/* 解码器：优先 WebCodecs（只有安全上下文才有），否则 WASM 软解（baseline），都不行就返回 null 由调用方退回截图 */
function makeDecoder(info,metaW,metaH,fall,done){
  if(window.VideoDecoder&&window.EncodedVideoChunk){
    var pend=null,raf=0,d=new VideoDecoder({output:function(f){if(pend)pend.close();pend=f;if(!raf)raf=requestAnimationFrame(function(){raf=0;var g=pend;pend=null;if(!g)return;if(cv.width!=g.displayWidth||cv.height!=g.displayHeight){cv.width=g.displayWidth;cv.height=g.displayHeight}cv.getContext('2d').drawImage(g,0,0);g.close();shown();fps('实时（硬解）')})},error:function(){fall('此浏览器无法解码')}});
    try{d.configure({codec:info.str,optimizeForLatency:true,avc:{format:'annexb'}})}catch(e){return done(null)}
    return done({kind:'wc',feed:function(key,ts,data){d.decode(new EncodedVideoChunk({type:key?'key':'delta',timestamp:ts,data:data}))},close:function(){try{d.close()}catch(e){}}});
  }
  if(info.profile!=66){return done(null)}
  loadScript('/lan/h264.js',function(ok){
    if(!ok||!window.TinyH264Module)return done(null);
    window.TinyH264Module().then(function(mod){
      var gl=/[?&]js=1/.test(location.search)?null:glInit(),ctx=gl?null:cv.getContext('2d'),img=null;
      window.__cost={n:0,sum:0,max:0,gl:!!gl};
      var dec=new window.TinyH264Decoder(mod,function(yuv,w,h){
        var cw=metaW&&metaW<=w?metaW:w,ch=metaH&&metaH<=h?metaH:h;
        if(cv.width!=cw||cv.height!=ch){cv.width=cw;cv.height=ch;img=null;if(gl)gl.viewport(0,0,cw,ch)}
        if(gl){glDraw(gl,yuv,w,h,cw,ch)}
        else{ /* 没有 WebGL：JS 逐像素转换（慢，仅作兜底） */
        if(!img)img=ctx.createImageData(cw,ch);var o=img.data,up=w*h,vp=up+(w*h>>2),hw=w>>1;
        for(var y=0;y<ch;y++){var yr=y*w,ur=(y>>1)*hw;for(var x=0;x<cw;x++){var Y=yuv[yr+x]-16,U=yuv[up+ur+(x>>1)]-128,V=yuv[vp+ur+(x>>1)]-128,c=1.164*Y;
          var r=c+1.596*V,g=c-0.392*U-0.813*V,b=c+2.017*U,i=(y*cw+x)<<2;o[i]=r<0?0:r>255?255:r;o[i+1]=g<0?0:g>255?255:g;o[i+2]=b<0?0:b>255?255:b;o[i+3]=255}}
        ctx.putImageData(img,0,0)}
        shown();fps('实时（软解）')});
      done({kind:'wasm',feed:function(key,ts,data){var t0=performance.now();dec.decode(data);var c=window.__cost;if(c){var dt=performance.now()-t0;c.n++;c.sum+=dt;if(dt>c.max)c.max=dt}},close:function(){try{dec.release()}catch(e){}}});
    },function(){done(null)});
  });
}
function glInit(){
  try{
    var g=cv.getContext('webgl',{antialias:false,alpha:false,preserveDrawingBuffer:true})||cv.getContext('experimental-webgl');if(!g)return null;
    function sh(t,src){var o=g.createShader(t);g.shaderSource(o,src);g.compileShader(o);if(!g.getShaderParameter(o,g.COMPILE_STATUS))throw 0;return o}
    var pr=g.createProgram();g.attachShader(pr,sh(g.VERTEX_SHADER,'attribute vec2 p;varying vec2 t;void main(){t=vec2((p.x+1.)*.5,(1.-p.y)*.5);gl_Position=vec4(p,0.,1.);}'));
    g.attachShader(pr,sh(g.FRAGMENT_SHADER,'precision mediump float;varying vec2 t;uniform sampler2D Y,U,V;uniform vec2 s;void main(){vec2 q=t*s;float y=1.164*(texture2D(Y,q).r-.0625);float u=texture2D(U,q).r-.5;float v=texture2D(V,q).r-.5;gl_FragColor=vec4(y+1.596*v,y-.392*u-.813*v,y+2.017*u,1.);}'));
    g.linkProgram(pr);if(!g.getProgramParameter(pr,g.LINK_STATUS))throw 0;g.useProgram(pr);
    var bf=g.createBuffer();g.bindBuffer(g.ARRAY_BUFFER,bf);g.bufferData(g.ARRAY_BUFFER,new Float32Array([-1,-1,1,-1,-1,1,1,1]),g.STATIC_DRAW);
    var loc=g.getAttribLocation(pr,'p');g.enableVertexAttribArray(loc);g.vertexAttribPointer(loc,2,g.FLOAT,false,0,0);
    g.pixelStorei(g.UNPACK_ALIGNMENT,1);
    var tx=[];['Y','U','V'].forEach(function(n,i){var t=g.createTexture();g.activeTexture(g.TEXTURE0+i);g.bindTexture(g.TEXTURE_2D,t);
      g.texParameteri(g.TEXTURE_2D,g.TEXTURE_MIN_FILTER,g.LINEAR);g.texParameteri(g.TEXTURE_2D,g.TEXTURE_MAG_FILTER,g.LINEAR);
      g.texParameteri(g.TEXTURE_2D,g.TEXTURE_WRAP_S,g.CLAMP_TO_EDGE);g.texParameteri(g.TEXTURE_2D,g.TEXTURE_WRAP_T,g.CLAMP_TO_EDGE);
      g.uniform1i(g.getUniformLocation(pr,n),i);tx.push(t)});
    g.__s=g.getUniformLocation(pr,'s');g.__dim='';return g;
  }catch(e){return null}
}
function glDraw(g,yuv,w,h,cw,ch){
  var up=w*h,hw=w>>1,hh=h>>1;
  g.activeTexture(g.TEXTURE0);g.texImage2D(g.TEXTURE_2D,0,g.LUMINANCE,w,h,0,g.LUMINANCE,g.UNSIGNED_BYTE,yuv.subarray(0,up));
  g.activeTexture(g.TEXTURE1);g.texImage2D(g.TEXTURE_2D,0,g.LUMINANCE,hw,hh,0,g.LUMINANCE,g.UNSIGNED_BYTE,yuv.subarray(up,up+hw*hh));
  g.activeTexture(g.TEXTURE2);g.texImage2D(g.TEXTURE_2D,0,g.LUMINANCE,hw,hh,0,g.LUMINANCE,g.UNSIGNED_BYTE,yuv.subarray(up+hw*hh,up+2*hw*hh));
  g.uniform2f(g.__s,cw/w,ch/h);g.drawArrays(g.TRIANGLE_STRIP,0,4);
}
function shown(){cv.style.display='block';im.style.display='none';say('')}
var cur=null,autoOk=true;
var hw=!!(window.VideoDecoder&&window.EncodedVideoChunk);
function label(){document.getElementById('hd').textContent=quality==1920?'超清':quality==1280?'高清':'流畅'}
function switchQ(q,manual){if(restarting||q==quality)return;if(manual)autoOk=false;restarting=true;quality=q;label();if(cur)cur.stop();say('正在切换清晰度…');live();setTimeout(function(){restarting=false},2500)}
/* 按手机解码能力自动选。静止画面每秒只有约 1 帧，凑不够平均值，所以看「最大单帧耗时」：高清档像素约是流畅档的 2.8 倍，
   估算耗时 < 20ms（留足 30fps 的余量）才升高清；高清档实测最大单帧 > 28ms 就退回流畅，并且不再自动升。 */
function autoQ(){var c=window.__cost;if(!autoOk||restarting||hw)return;
  if(quality==720){ if(c?(c.n>=5&&c.max*2.8<20):!!window.VideoDecoder) switchQ(1280,false) }
  else if(c&&c.n>=5&&c.max>28){autoOk=false;switchQ(720,false)}}
var qp=(/[?&]q=(\\d+)/.exec(location.search)||[])[1],quality=qp==='1920'&&hw?1920:qp==='1280'?1280:qp==='720'?720:(hw?1920:720),restarting=false;
function live(){
  var ws=new WebSocket((location.protocol=='https:'?'wss://':'ws://')+location.host+'/lan-ws/'+token+'?size='+quality+'&hw='+(hw?1:0));
  ws.binaryType='arraybuffer'; send=function(op,a,x,y){ if(ws.readyState!=1)return; if(op==1){var p=x,v=new DataView(new ArrayBuffer(10));v.setUint8(0,1);v.setUint8(1,a);v.setInt32(2,Math.round(p.x*(vidW-1)));v.setInt32(6,Math.round(p.y*(vidH-1)));ws.send(v.buffer)}else{var k=new DataView(new ArrayBuffer(6));k.setUint8(0,2);k.setUint8(1,a);k.setInt32(2,x);ws.send(k.buffer)} }; var dec=null,cfg=null,gotKey=false,opened=false,fell=false,metaW=0,metaH=0,making=false;
  cur={stop:function(){fell=true;send=null;try{ws.close()}catch(e){} if(dec)dec.close()}};
  setTimeout(autoQ,6000);setTimeout(autoQ,16000);
  function fall(why){if(fell)return;fell=true;send=null;try{ws.close()}catch(e){} if(dec)dec.close(); useSnap(why)}
  function conf(){var info=codecOf(cfg);if(!info)return fall('无法识别视频参数');if(dec){dec.close();dec=null}gotKey=false;making=true;
    makeDecoder(info,metaW,metaH,fall,function(d){making=false;if(!d)return fall(window.VideoDecoder?'此浏览器不支持':'此浏览器不支持实时解码');dec=d;if(d.kind=='wasm')dec.feed(false,0,cfg);try{ws.send(new Uint8Array([4]))}catch(x){}})}
  ws.onopen=function(){opened=true};
  ws.onmessage=function(e){ if(typeof e.data==='string'){try{var m=JSON.parse(e.data);if(m.type==='meta'){metaW=m.width;metaH=m.height;vidW=m.width;vidH=m.height}else if(m.type==='error')say(m.msg)}catch(x){}return}
    var b=new Uint8Array(e.data),ty=b[0],p=b.subarray(9);
    if(ty==0){var same=cfg&&cfg.length==p.length&&cfg.every(function(v,k){return v==p[k]});cfg=p.slice();if(!same||(!dec&&!making))conf();return}
    if(!dec)return; if(ty==1)gotKey=true; if(!gotKey)return;
    var d=p; if(ty==1&&dec.kind=='wc'){d=new Uint8Array(cfg.length+p.length);d.set(cfg,0);d.set(p,cfg.length)}
    try{dec.feed(ty==1,Number(new DataView(b.buffer,b.byteOffset).getBigUint64(1)),d)}catch(x){gotKey=false}};
  ws.onclose=function(ev){ if(fell)return; if(ev.code==4005||!opened)return fall(ev.reason||'实时通道不可用'); say('连接已断开，请刷新页面');};
}
/* ---- 官方 BgsSdk 通道（AIBOX_L02 且允许操作的二维码）：手机连电脑上的 /lan-bgs/<令牌>，由电脑转到设备节点 ---- */
var BG=[[540,960,1536,30,'流畅'],[720,1280,3072,30,'高清'],[1080,1920,6144,30,'超清']],bgi=2;
function startBgs(info){
  var st=document.getElementById('stage');st.innerHTML='<div id="bgs"></div>';
  var hd=document.getElementById('hd');hd.textContent=BG[bgi][4];
  document.body.classList.add('ctl');
  var s=document.createElement('script');s.src='/lan/bgs.js';
  s.onerror=function(){say('官方播放组件加载失败，改用通用模式');st.innerHTML='<canvas id="c"></canvas><img id="i" alt="">';cv=document.getElementById('c');im=document.getElementById('i');startNormal(true)};
  s.onload=function(){
    var r=window.redfinger;
    var tries=0,lastTry=Date.now()+1500;
    function apply(){var q=BG[bgi];r.setStreamConfig(q[0],q[1],q[2],q[3]);hd.textContent=q[4]}
    /* 画质要等 SDK 开始出画面（第一次上报运行信息）后再申请：连接刚打开时申请会被忽略，且 canvas 渲染路径下 onRenderedFirstFrame 不触发 */
    r.onOpen=function(c,ok){if(!ok)say('连接设备失败（'+c+'）：请确认电脑能访问设备所在网络')};
    r.onErrorMessage=function(c){mode('通道错误 '+c)};
    r.onRenderedFirstFrame=function(){say('')};
    r.onRunInformation=function(t,i){var q=BG[bgi],now=Date.now();if(tries<4&&now-lastTry>4000&&Math.abs(i.width-q[0])>16){tries++;lastTry=now;apply()}else if(Math.abs(i.width-q[0])<=16)tries=0;mode('官方通道 '+i.perSecondFPS+' 帧/秒 · '+i.width+'×'+i.height+' · 延迟 '+i.netDelay+'ms')};
    r.config.isWebRtc=false;r.config.devLevel=0;r.config.devWidth=720;r.config.devHeight=1280;
    r.config.isMicrophoneLive=true;r.config.isCameraLive=true;r.config.isAudioPlay=true;
    setupMedia(r);setupSound(r);
    r.decoder.url=r.decoder.httpsURL=location.origin+'/lan/dec/'; /* 解码器改从本机加载，不再访问厂商 CDN */
    r.config.isReport=false;r.config.isReportET=false; /* 官方 SDK 默认会向厂商的 gathers.gc.com.cn 上报错误和埋点，Lite 不允许任何对外请求 */
    r.setProtocol(location.protocol=='https:'?'wss':'ws');r.setNavBarState(1);
    var tok={padCode:info.pad,resultInfo:{remoteList:[{remoteWsIp:location.hostname,remoteWsPort:location.port+'/lan-bgs/'+token}],sessionId:'2',userid:'1'}};
    say('正在连接设备…');
    try{r.play('bgs',r.VIDEO_BITRATE_HD,'',tok)}catch(e){say('官方通道启动失败');}
    document.getElementById('kb').onclick=function(){r.sendCommand(r.KEY_TYPE.KEY_BACK)};
    document.getElementById('kh').onclick=function(){r.sendCommand(r.KEY_TYPE.KEY_HOMEPAGE)};
    document.getElementById('kr').onclick=function(){r.sendCommand(r.KEY_TYPE.KEY_MENU)};
    hd.onclick=function(){bgi=(bgi+1)%BG.length;tries=0;lastTry=0;apply()};
  };
  document.head.appendChild(s);
}

/* ---- 手机摄像头/麦克风 → 设备：设备里的应用请求相机(199前置/212后置)或麦克风(211)时，SDK 才向浏览器申请并推流；必须 HTTPS ---- */
function setupMedia(r){
  var chip=document.getElementById('cm'),cams=[],ci=0,live={cam:false,mic:false},off=false;
  if(!window.isSecureContext||!navigator.mediaDevices){chip.hidden=false;chip.textContent='相机/麦克风不可用：需要 HTTPS 访问';chip.className='warn';return}
  function show(){var t=[];if(live.cam)t.push('相机');if(live.mic)t.push('麦克风');
    chip.hidden=off?false:!t.length;chip.className=off?'off':'on';chip.textContent=off?'已关闭相机和麦克风，点此恢复':'设备正在使用手机'+t.join('、')+(live.cam?' · 点此切换镜头':'')}
  r.onSensorInput=function(code,state){
    if(code==199||code==212)live.cam=state==1;else if(code==211)live.mic=state==1;else return;
    show()};
  r.onOpenCameraFail=function(){live.cam=false;chip.hidden=false;chip.className='warn';chip.textContent='无法打开手机摄像头：请在浏览器里允许相机权限'};
  chip.onclick=function(){
    if(off){off=false;r.setCameraRight(true);r.setMicroRight(true);show();return}
    if(!live.cam){off=true;r.setCameraRight(false);r.setMicroRight(false);live.cam=live.mic=false;show();return}
    navigator.mediaDevices.enumerateDevices().then(function(ds){cams=ds.filter(function(d){return d.kind=='videoinput'});if(cams.length<2){off=true;r.setCameraRight(false);r.setMicroRight(false);live.cam=live.mic=false;show();return}
      ci=(ci+1)%cams.length;r.setCameraDevice(cams[ci].deviceId)})};
  chip.oncontextmenu=function(e){e.preventDefault();if(!off){off=true;r.setCameraRight(false);r.setMicroRight(false);live.cam=live.mic=false;show()}};
}

/* ---- 设备声音 → 手机外放：浏览器要求先有一次点击/触摸才允许出声，所以首次触摸时启动，之后可用左上角喇叭开关 ---- */
function setupSound(r){
  var b=document.getElementById('sp'),on=true,started=false;
  function paint(){b.textContent=on?'🔊':'🔇';b.setAttribute('aria-label',on?'关闭设备声音':'开启设备声音')}
  function start(){if(started||!on)return;started=true;try{r.audioPauseOrResume(true)}catch(e){started=false}}
  document.addEventListener('touchend',start,{once:false,passive:true});document.addEventListener('click',start,{passive:true});
  b.onclick=function(e){e.stopPropagation();on=!on;try{r.audioPauseOrResume(on)}catch(x){}started=on;paint()};
  b.hidden=false;paint();
}
function startNormal(fromBgs){
  document.getElementById('hd').onclick=function(){switchQ(hw?(quality==1920?1280:1920):(quality==1280?720:1280),true)};label();
  if(window.WebSocket&&(window.VideoDecoder||window.WebAssembly)){say('正在建立实时画面…');live()}else{useSnap('此浏览器不支持实时解码')}
  if(!fromBgs)fetch('/lan/info/'+token).then(function(r){return r.json()}).then(function(j){if(j&&j.control)setupControl()}).catch(function(){});
}
fetch('/lan/info/'+token).then(function(r){return r.json()}).then(function(j){
  if(j&&j.control&&j.bgs&&window.WebSocket){startBgs(j.bgs)}else{startNormal(false)}
}).catch(function(){startNormal(false)});
})();
</script></body></html>
""";
}
